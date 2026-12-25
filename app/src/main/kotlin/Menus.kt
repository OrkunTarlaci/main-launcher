package io.github.orkuntarlaci.sade

import android.content.Intent
import android.content.pm.ShortcutInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PopupLayer(state: HomeState, byKey: Map<String, AppEntry>, addWidget: (Area) -> Unit, perform: (Action) -> Unit) {
    val popup = state.popup ?: return
    val close = { state.popup = null }
    Box(
        // Saat ayarlanırken arkadaki değişiklik görünsün.
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (popup == Popup.ClockMenu) 0f else 0.6f))
            .semantics { onClick("Menüyü kapat") { close(); true } }
            .pointerInput(Unit) { detectTapGestures { close() } }
            .navigationBarsPadding().padding(12.dp),
        if (popup is Popup.FolderView) Alignment.Center else Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().background(Ink.sheet, RoundedCornerShape(24.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState()).padding(8.dp),
        ) {
            when (popup) {
                is Popup.AppMenu -> if (popup.entry.shortcut == null) AppMenu(popup.entry, close) else ShortcutMenu(popup.entry, close)
                is Popup.LiveMenu -> LiveMenu(popup.item, close)
                is Popup.FolderView -> FolderView(state, popup.id, byKey)
                Popup.AddToTop -> AddToTop(close)
                Popup.TopMenu -> {
                    MenuRow(Rounded.Add, "Uygulama ekle") { state.popup = Popup.AddToTop }
                    MenuRow(Rounded.Widgets, "Widget ekle") {
                        close()
                        addWidget(Area.TOP)
                    }
                }
                Popup.HomeMenu -> HomeMenu(state, addWidget, perform)
                Popup.ClockMenu -> ClockSizes()
            }
        }
    }
}

@Composable
fun MenuRow(icon: ImageVector, text: String, tint: Color = Ink.text, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Glyph(icon, null, tint = tint)
    Label(text, Modifier.padding(start = 16.dp), size = 16, color = tint, lines = 1)
}

@Composable
private fun AppMenu(entry: AppEntry, close: () -> Unit) {
    val app = LocalContext.current.app
    val s = LocalSettings.current
    val shortcuts by produceState(emptyList<ShortcutInfo>(), entry) { value = app.apps.shortcuts(entry) }
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(entry, 40.dp)
        Label(entry.label, Modifier.padding(start = 14.dp), size = 18, weight = FontWeight.Medium, lines = 1)
    }
    shortcuts.forEach { shortcut ->
        MenuRow(Rounded.Bolt, (shortcut.shortLabel ?: shortcut.longLabel ?: return@forEach).toString()) {
            close()
            app.apps.start(shortcut)
        }
    }
    val inDock = entry.key in s.dock.orEmpty()
    MenuRow(if (inDock) Rounded.Remove else Rounded.Add, if (inDock) "Ana ekrandan çıkar" else "Ana ekrana ekle") {
        close()
        app.settings.update { it.copy(dock = it.dock.orEmpty().let { d -> if (inDock) d - entry.key else d + entry.key }) }
    }
    val inSide = entry.key in s.side.orEmpty()
    MenuRow(if (inSide) Rounded.Remove else Rounded.Add, if (inSide) "Yan panelden çıkar" else "Yan panele ekle") {
        close()
        app.settings.update { it.copy(side = it.side.orEmpty().let { d -> if (inSide) d - entry.key else d + entry.key }) }
    }
    val pinned = entry.key in topApps()
    MenuRow(if (pinned) Rounded.Remove else Rounded.Add, if (pinned) "Üst panelden çıkar" else "Üst panele ekle") {
        close()
        if (pinned) app.widgets.removeApp(entry.key, Area.TOP) else if (!app.widgets.placeApp(entry.key, Area.TOP)) app.tell("Üst panelde yer yok")
    }
    MenuRow(Rounded.VisibilityOff, if (entry.key in s.hidden) "Listede göster" else "Listeden gizle") {
        close()
        app.settings.update { it.copy(hidden = if (entry.key in it.hidden) it.hidden - entry.key else it.hidden + entry.key) }
    }
    MenuRow(Rounded.Info, "Uygulama bilgisi") {
        close()
        app.apps.info(entry)
    }
    MenuRow(Rounded.Delete, "Kaldır", Ink.dot) {
        close()
        app.apps.uninstall(entry)
    }
}

@Composable
private fun ShortcutMenu(entry: AppEntry, close: () -> Unit) {
    val app = LocalContext.current.app
    val s = LocalSettings.current
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(entry, 40.dp)
        Label(entry.label, Modifier.padding(start = 14.dp), size = 18, weight = FontWeight.Medium, lines = 1)
    }
    if (entry.key !in s.side.orEmpty()) MenuRow(Rounded.Add, "Yan panele ekle") {
        close()
        app.settings.update { it.copy(side = it.side.orEmpty() + entry.key) }
    }
    if (entry.key !in topApps()) MenuRow(Rounded.Add, "Üst panele ekle") {
        close()
        if (!app.widgets.placeApp(entry.key, Area.TOP)) app.tell("Üst panelde yer yok")
    }
    if (entry.key !in s.dock.orEmpty()) MenuRow(Rounded.Add, "Kenar sütununa ekle") {
        close()
        app.settings.update { it.copy(dock = it.dock.orEmpty() + entry.key) }
    }
    MenuRow(Rounded.Delete, "Simgeyi kaldır", Ink.dot) {
        close()
        app.settings.update { v -> v.without(entry.key).let { it.copy(folders = it.folders.map { f -> f.copy(apps = f.apps - entry.key) }) } }
        app.widgetItems.update { all -> all.filter { it.app != entry.key } }
        app.apps.releaseUnused()
    }
}

@Composable
private fun LiveMenu(item: Item.Live, close: () -> Unit) {
    val app = LocalContext.current.app
    val key = item.key
    val s = LocalSettings.current
    val info = app.widgets.info(item.id)
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        WidgetPreview(item.id, 40.dp)
        Label(item.label, Modifier.padding(start = 14.dp), size = 18, weight = FontWeight.Medium, lines = 1)
    }
    if (key !in s.side.orEmpty()) MenuRow(Rounded.Add, "Yan panele taşı") {
        close()
        app.settings.update { v -> v.without(key).let { it.copy(side = it.side.orEmpty() + key) } }
    }
    MenuRow(Rounded.Add, "Üst panele taşı") {
        close()
        if (!app.widgets.release(item.id, Area.TOP)) app.tell("Üst panelde yer yok")
    }
    if (key !in s.dock.orEmpty() && info != null && app.widgets.fitsDock(info)) MenuRow(Rounded.Add, "Kenar sütununa taşı") {
        close()
        app.settings.update { v -> v.without(key).let { it.copy(dock = it.dock.orEmpty() + key) } }
    }
    MenuRow(Rounded.Delete, "Kaldır", Ink.dot) {
        close()
        app.widgets.remove(item.id)
    }
}

@Composable
private fun FolderView(state: HomeState, id: String, byKey: Map<String, AppEntry>) {
    val folder = LocalSettings.current.folders.find { it.id == id } ?: return
    val apps = folder.apps.mapNotNull(byKey::get)
    Label(folder.name, Modifier.fillMaxWidth().padding(14.dp), size = 18, weight = FontWeight.Medium, align = TextAlign.Center)
    if (apps.isEmpty()) Label(
        "Bu klasör boş. Ayarlar > Klasör bölümünden uygulama ekle.",
        Modifier.fillMaxWidth().padding(20.dp), color = Ink.soft, align = TextAlign.Center,
    )
    apps.chunked(4).forEach { line ->
        Row(Modifier.fillMaxWidth()) {
            line.forEach { Box(Modifier.weight(1f)) { Tile(state, Item.Single(it)) } }
            repeat(4 - line.size) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun topApps(): Set<String> {
    val items by LocalContext.current.app.widgetItems.flow.collectAsStateWithLifecycle()
    return items.mapNotNullTo(HashSet()) { i -> i.app.takeIf { i.area == Area.TOP } }
}

/** Üst panele eklenecekler. Dokununca eklenir ya da çıkar, liste açık kalır. */
@Composable
private fun AddToTop(close: () -> Unit) {
    val app = LocalContext.current.app
    val chosen = topApps()
    val all by app.apps.all.collectAsStateWithLifecycle()
    Label("Üst panele ekle", Modifier.padding(horizontal = 20.dp, vertical = 14.dp), size = 18, weight = FontWeight.Medium)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
        items(all, { it.key }) { e ->
            CheckRow(Item.Single(e), e.key in chosen) {
                if (e.key in chosen) app.widgets.removeApp(e.key, Area.TOP) else if (!app.widgets.placeApp(e.key, Area.TOP)) app.tell("Üst panelde yer yok")
            }
        }
    }
    MenuRow(Rounded.Check, "Bitti", Ink.accent, close)
}

@Composable
private fun HomeMenu(state: HomeState, addWidget: (Area) -> Unit, perform: (Action) -> Unit) {
    val context = LocalContext.current
    val close = { state.popup = null }
    MenuRow(Rounded.Widgets, "Ana ekrana widget ekle") {
        close()
        addWidget(Area.HOME)
    }
    MenuRow(Rounded.Add, "Widget sayfasına ekle") {
        close()
        addWidget(Area.PAGE)
    }
    MenuRow(Rounded.Schedule, "Saat ve tarih boyutu") { state.popup = Popup.ClockMenu }
    MenuRow(Rounded.Wallpaper, "Duvar kâğıdı seç") {
        close()
        context.app.settings.update { it.copy(wallpaper = true) }
        context.open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Duvar kâğıdı"))
    }
    MenuRow(Rounded.Settings, "Launcher ayarları") {
        close()
        perform(Action.SETTINGS)
    }
}

/** Ana ekranda ve ayarlarda aynı satırlar. */
@Composable
fun ClockSizes() {
    val store = LocalContext.current.app.settings
    val s = LocalSettings.current
    StepRow("Saat boyutu", s.clockSize, 40..108, 4) { v -> store.update { it.copy(clockSize = v) } }
    StepRow("Tarih boyutu", s.dateSize, 14..36, 2) { v -> store.update { it.copy(dateSize = v) } }
}
