package io.github.orkuntarlaci.sade

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID

@Composable
fun PageContent(page: Page) {
    val context = LocalContext.current
    val store = context.app.settings
    val s = LocalSettings.current
    when (page) {
        Page.HOME -> {
            SwitchRow("Arama çubuğu", s.homeSearch) { v -> store.update { it.copy(homeSearch = v) } }
            SwitchRow("Saat", s.homeClock) { v -> store.update { it.copy(homeClock = v) } }
            SwitchRow("Tarih", s.homeDate) { v -> store.update { it.copy(homeDate = v) } }
            ClockSizes()
            ActionRow("Ana ekrana widget ekle") {
                context.startActivity(Intent(context, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_ADD_WIDGET, true))
            }
            ActionRow("Varsayılan launcher'ı değiştir") { context.openHomeSettings() }
        }
        Page.DOCK -> {
            ChoiceRow("Yeri", DockSide.entries, s.dockSide, { it.title }) { v -> store.update { it.copy(dockSide = v) } }
            StepRow("İkon boyutu", s.dockIcon, 32..56, 4) { v -> store.update { it.copy(dockIcon = v) } }
            SwitchRow("Uygulama listesi düğmesi", s.dockListButton) { v -> store.update { it.copy(dockListButton = v) } }
            Band("Uygulamalar")
            ItemsEditor(s.dock.orEmpty()) { f -> store.update { it.copy(dock = f(it.dock.orEmpty())) } }
        }
        Page.TOP -> TopGridRows()
        Page.LIST -> {
            StepRow("Sütun sayısı", s.listColumns, 3..6) { v -> store.update { it.copy(listColumns = v) } }
            SwitchRow("Harf çubuğu", s.listLetters) { v -> store.update { it.copy(listLetters = v) } }
            Band("Gizli uygulamalar")
            Note("Gizlenen uygulama listede çıkmaz. Aramada tam adını yazınca bulunur.")
            ItemsEditor(s.hidden.toList(), folders = false, ordered = false) { f -> store.update { it.copy(hidden = f(it.hidden.toList()).toSet()) } }
        }
        Page.MENU -> {
            val rows = menuOf(s.menu)
            fun save(change: (List<MenuItem>) -> List<MenuItem>) = store.update { it.copy(menu = change(menuOf(it.menu)).map(MenuItem::name)) }
            Note("Uygulamaya basılı tutunca açılan menü. Sağdaki tutamaktan sürükleyerek sırala, çarpıyla çıkar.")
            OrderList(rows, { it.name }, { it.title }, { Glyph(it.icon, null, tint = if (it == MenuItem.REMOVE) Ink.dot else Ink.text) }, { key, to ->
                save { list -> MenuItem.valueOf(key).let { m -> (list - m).toMutableList().apply { add(to.coerceIn(0, size), m) } } }
            }) { key -> save { it - MenuItem.valueOf(key) } }
            val off = MenuItem.entries - rows.toSet()
            if (off.isNotEmpty()) Band("Menüde olmayanlar")
            off.forEach { m -> MenuRow(Rounded.Add, m.title, Ink.soft) { save { it + m } } }
            if (s.menu != null) ActionRow("Varsayılana döndür") { store.update { it.copy(menu = null) } }
        }
        Page.SEARCH -> {
            SwitchRow("Kişilerde ara", s.searchContacts) { v -> store.update { it.copy(searchContacts = v) } }
            if (s.searchContacts) ContactsPermission()
            SwitchRow("Web'de ara", s.searchWeb) { v -> store.update { it.copy(searchWeb = v) } }
            if (s.searchWeb) ChoiceRow("Arama motoru", WebEngine.entries, s.webEngine, { it.title }) { v -> store.update { it.copy(webEngine = v) } }
            ActionRow("Arama sıralamasını sıfırla", "Çok açtığın uygulamalar aramada öne gelir. Bu bilgi telefondan çıkmaz.") {
                context.app.usage.update { emptyMap() }
                context.tell("Sıralama sıfırlandı")
            }
        }
        Page.DESKTOP -> {
            SwitchRow("Duvar kâğıdını göster", s.wallpaper, "Kapalıyken zemin tam siyahtır, AMOLED ekranda daha az pil harcar") { v ->
                store.update { it.copy(wallpaper = v) }
            }
            ActionRow("Duvar kâğıdı seç") { context.open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Duvar kâğıdı")) }
            SwitchRow("Düzeni kilitle", s.lockWidgets, "Widget ve uygulamalar sürüklenemez") { v -> store.update { it.copy(lockWidgets = v) } }
        }
        Page.LOOK -> {
            StepRow("İkon boyutu", s.iconSize, 36..64, 4) { v -> store.update { it.copy(iconSize = v) } }
            ChoiceRow("İkon şekli", IconShape.entries, s.iconShape, { it.title }) { v -> store.update { it.copy(iconShape = v) } }
            SwitchRow("Uygulama adları", s.labels) { v -> store.update { it.copy(labels = v) } }
        }
        Page.DOTS -> {
            SwitchRow("Bildirim noktası", s.dots, "Bildirimi olan uygulamanın ikonunda nokta gösterir") { v -> store.update { it.copy(dots = v) } }
            var allowed by remember { mutableStateOf(true) }
            LifecycleResumeEffect(Unit) {
                allowed = DotsService.allowed(context)
                onPauseOrDispose { }
            }
            if (s.dots && !allowed) ActionRow("Bildirim erişimi ver", "Yalnızca hangi uygulamanın bildirimi olduğuna bakılır, içerik okunmaz") {
                context.open(
                    Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        SystemSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, DotsService.component(context).flattenToString(),
                    ),
                )
            }
        }
        Page.FOLDERS -> FoldersPage()
        Page.GESTURES -> {
            GestureRow("Yukarı kaydır", s.swipeUp) { v -> store.update { it.copy(swipeUp = v) } }
            GestureRow("Aşağı kaydır", s.swipeDown) { v -> store.update { it.copy(swipeDown = v) } }
            GestureRow("Soldan sağa kaydır", s.swipeRight) { v -> store.update { it.copy(swipeRight = v) } }
            GestureRow("Sağdan sola kaydır", s.swipeLeft) { v -> store.update { it.copy(swipeLeft = v) } }
            GestureRow("Çift dokun", s.doubleTap) { v -> store.update { it.copy(doubleTap = v) } }
        }
        Page.MOTION -> {
            ChoiceRow("Animasyon hızı", Speed.entries, s.speed, { it.title }) { v -> store.update { it.copy(speed = v) } }
            SwitchRow("Basılı tutunca titreşim", s.haptics) { v -> store.update { it.copy(haptics = v) } }
        }
        Page.SIDE -> {
            SwitchRow("Favori kişiler", s.sideContacts) { v -> store.update { it.copy(sideContacts = v) } }
            if (s.sideContacts) ContactsPermission()
            Band("Hızlı uygulamalar")
            ItemsEditor(s.side.orEmpty()) { f -> store.update { it.copy(side = f(it.side.orEmpty())) } }
        }
        Page.UPDATE -> UpdatePage()
    }
}

/** Beş hareketin seçenekleri alt alta uzamasın diye yalnızca dokunulan açılır. */
@Composable
private fun GestureRow(title: String, selected: Action, onChange: (Action) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val app = LocalContext.current.app
    val shown = app.usable(selected)
    if (open) ChoiceRow(title, Action.entries.filter { app.usable(it) == it }, shown, { it.title }) {
        onChange(it)
        open = false
    } else ActionRow(title, shown.title) { open = true }
}

@Composable
private fun ContactsPermission() {
    val context = LocalContext.current
    val activity: Activity? = LocalActivity.current
    var allowed by remember { mutableStateOf(context.canReadContacts()) }
    LifecycleResumeEffect(Unit) {
        allowed = context.canReadContacts()
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        // Kalıcı reddedildiyse Android bir daha sormaz; uygulama ayarına götür.
        if (!ok && activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) == false) {
            context.open(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    if (!allowed) ActionRow("Kişi izni ver", "İzin olmadan kişiler görünmez") { ask.launch(Manifest.permission.READ_CONTACTS) }
}

/** Seçili öğeleri sıralar, altındaki listeden yenisini ekler. */
@Composable
private fun ItemsEditor(
    keys: List<String>, folders: Boolean = true, ordered: Boolean = true, change: ((List<String>) -> List<String>) -> Unit,
) {
    val app = LocalContext.current.app
    val s = LocalSettings.current
    val all by app.apps.all.collectAsStateWithLifecycle()
    val pinned by app.apps.pinned.collectAsStateWithLifecycle()
    val byKey = remember(all, pinned) { (all + pinned).associateBy { it.key } }
    val chosen = remember(keys, byKey, s.folders) { resolve(keys, byKey, s.folders, app.widgets::label) }
    var adding by rememberSaveable { mutableStateOf(false) }

    if (!adding) {
        if (ordered) OrderList(chosen, { key, to ->
            change { list ->
                // Kaldırılmış uygulamaların anahtarları görünmez; sıra görünen komşuya göre kurulur.
                val target = chosen.getOrNull(to)?.key
                val at = list.indexOf(target)
                if (at < 0) list else (list - key).toMutableList().apply { add(at.coerceAtMost(size), key) }
            }
        }) { key -> change { it - key } }
        else chosen.forEach { CheckRow(it, true) { change { l -> l - it.key } } }
        MenuRow(Rounded.Add, "Uygulama ekle", Ink.accent) { adding = true }
    } else {
        MenuRow(Rounded.Check, "Bitti", Ink.accent) { adding = false }
        if (folders) s.folders.forEach { f ->
            val item = Item.Group(f, f.apps.mapNotNull(byKey::get))
            CheckRow(item, item.key in keys) { change { l -> if (item.key in l) l - item.key else l + item.key } }
        }
        all.forEach { e ->
            CheckRow(Item.Single(e), e.key in keys) { change { l -> if (e.key in l) l - e.key else l + e.key } }
        }
    }
}

@Composable
fun CheckRow(item: Item, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).height(56.dp).padding(horizontal = 20.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    ItemIcon(item, 36.dp)
    Label(item.title, Modifier.weight(1f).padding(start = 14.dp), size = 16, lines = 1)
    if (on) Glyph(Rounded.Check, "Seçili", tint = Ink.accent)
}

@Composable
private fun FoldersPage() {
    val store = LocalContext.current.app.settings
    val s = LocalSettings.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    fun edit(id: String, change: (Folder) -> Folder) = store.update { v -> v.copy(folders = v.folders.map { if (it.id == id) change(it) else it }) }

    val folder = s.folders.find { it.id == open }
    if (folder == null) {
        Note("Klasörler ana ekran sütununa ve yan panele eklenebilir.")
        s.folders.forEach { f -> ActionRow(f.name, "${f.apps.size} uygulama") { open = f.id } }
        MenuRow(Rounded.Add, "Yeni klasör", Ink.accent) {
            val f = Folder(UUID.randomUUID().toString(), "Klasör ${s.folders.size + 1}")
            store.update { it.copy(folders = it.folders + f, dock = it.dock.orEmpty() + (FOLDER_PREFIX + f.id)) }
            open = f.id
        }
        return
    }
    androidx.activity.compose.BackHandler { open = null }
    Field(folder.name, "Klasör adı", Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { name -> edit(folder.id) { it.copy(name = name) } }
    ItemsEditor(folder.apps, folders = false) { f -> edit(folder.id) { it.copy(apps = f(it.apps)) } }
    Box(Modifier.padding(top = 16.dp)) {
        ActionRow("Klasörü sil", "Uygulamalar silinmez") {
            val key = FOLDER_PREFIX + folder.id
            store.update { it.copy(folders = it.folders.filter { f -> f.id != folder.id }, dock = it.dock.orEmpty() - key, side = it.side.orEmpty() - key) }
            open = null
        }
    }
}

@Composable
private fun UpdatePage() {
    val context = LocalContext.current
    val updater = context.app.updater
    val s = LocalSettings.current
    val state by updater.flow.collectAsStateWithLifecycle()
    Note("Kurulu sürüm: ${BuildConfig.VERSION_NAME}")
    when (val u = state) {
        UpdateState.Idle -> ActionRow("Güncellemeyi denetle") { updater.check() }
        UpdateState.Checking -> Note("Denetleniyor…")
        UpdateState.Current -> ActionRow("Güncellemeyi denetle", "En yeni sürüm kurulu") { updater.check() }
        is UpdateState.Failed -> ActionRow("Tekrar dene", u.message) { updater.check() }
        is UpdateState.Downloading -> Note("İndiriliyor: %${u.percent}")
        is UpdateState.Installing -> ActionRow("Kurulum onayını bekliyor", "Onay ekranını kapattıysan yeniden denemek için dokun") { updater.download(u.release) }
        is UpdateState.Available -> {
            Band("${u.release.tag} hazır")
            u.release.body?.trim()?.takeIf { it.isNotEmpty() }?.let { Note(it) }
            val mb = (u.release.apk(BuildConfig.DOTS)?.size ?: 0) / 1_000_000.0
            ActionRow("İndir ve kur", "%.1f MB".format(TR, mb)) {
                if (context.packageManager.canRequestPackageInstalls()) updater.download(u.release)
                else {
                    context.fail("Önce bu uygulamaya kurulum izni ver")
                    context.open(Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)))
                }
            }
        }
    }
    SwitchRow("Kendiliğinden denetle", s.autoUpdateCheck, "Günde en çok bir kez, launcher açıkken") { v ->
        context.app.settings.update { it.copy(autoUpdateCheck = v) }
    }
}
