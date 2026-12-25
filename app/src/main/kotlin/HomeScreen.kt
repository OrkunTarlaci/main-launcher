package io.github.orkuntarlaci.sade

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.delay

/** Sütun ve panellerde duran şey: uygulama, klasör ya da uygulama gibi duran küçük widget. */
sealed interface Item {
    val key: String
    data class Single(val entry: AppEntry) : Item { override val key get() = entry.key }
    data class Group(val folder: Folder, val apps: List<AppEntry>) : Item { override val key get() = FOLDER_PREFIX + folder.id }
    data class Live(val id: Int, val label: String) : Item { override val key get() = widgetKey(id) }
}

/** Kayıtlı anahtarları kurulu uygulamalara çevirir; kaldırılmış olanlar sessizce düşer. */
fun resolve(
    keys: List<String>, byKey: Map<String, AppEntry>, folders: List<Folder>, label: (Int) -> String = { "" },
): List<Item> = keys.mapNotNull { key ->
    val widget = widgetIdOf(key)
    if (widget != null) Item.Live(widget, label(widget))
    else if (key.startsWith(FOLDER_PREFIX)) folders.find { FOLDER_PREFIX + it.id == key }?.let { f -> Item.Group(f, f.apps.mapNotNull(byKey::get)) }
    else byKey[key]?.let { Item.Single(it) }
}

@Composable
fun HomeScreen(state: HomeState, perform: (Action) -> Unit, addWidget: (Area) -> Unit, listen: () -> Unit) {
    val app = LocalContext.current.app
    val settings = LocalSettings.current
    val all by app.apps.all.collectAsStateWithLifecycle()
    val pinned by app.apps.pinned.collectAsStateWithLifecycle()
    val byKey = remember(all, pinned) { (all + pinned).associateBy { it.key } }
    val current by rememberUpdatedState(settings)
    val act by rememberUpdatedState(perform)

    // Paneller ilk karenin ardından, boşta hazırlanır; ilk kaydırma takılmaz.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(all.isNotEmpty()) {
        if (all.isNotEmpty()) {
            delay(500)
            warm = true
        }
    }

    BackHandler {
        when {
            state.popup != null -> state.popup = null
            state.editing != null -> state.editing = null
            else -> state.close()
        }
    }

    Box(
        Modifier.fillMaxSize()
            // Açık renk duvar kâğıdında da saat okunsun diye hafif karartma.
            .background(if (settings.wallpaper) Color.Black.copy(alpha = 0.35f) else Color.Black)
            .onSizeChanged { state.size = it }
            .dragHost(state) { app.drop(state) }
            .homeSwipes(state, { edge ->
                when (edge) {
                    Edge.BOTTOM -> current.swipeUp
                    Edge.TOP -> current.swipeDown
                    Edge.LEFT -> current.swipeRight
                    else -> current.swipeLeft
                }
            }, { act(it) }),
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - state.progress }) {
            HomeContent(state, byKey, act, listen)
        }
        PanelLayer(state, Panel.LIST, warm) { AppListPanel(state, all, listen) }
        PanelLayer(state, Panel.FAVORITES, warm) { TopPanel(state, byKey) { addWidget(Area.TOP) } }
        PanelLayer(state, Panel.SIDE, warm) { SidePanel(state, byKey, listen) }
        PanelLayer(state, Panel.WIDGETS, warm) { WidgetPage(state) { addWidget(Area.PAGE) } }
        if (state.panel == Panel.SEARCH) PanelLayer(state, Panel.SEARCH, true) { SearchPanel(state, all, listen) }
        PopupLayer(state, byKey, addWidget, act)
        DragLayer(state)
    }
}

/** Panel kapalıyken yerleştirilmez: çizilmez, dokunuş almaz. */
@Composable
private fun PanelLayer(state: HomeState, panel: Panel, warm: Boolean, content: @Composable () -> Unit) {
    val shown by remember { derivedStateOf { state.panel == panel } }
    var kept by remember { mutableStateOf(false) }
    if (shown || warm) kept = true
    if (!kept) return
    val background = if (LocalSettings.current.wallpaper) Color.Black.copy(alpha = 0.82f) else Color.Black
    Box(
        Modifier.fillMaxSize()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                layout(p.width, p.height) {
                    if (state.panel == panel) p.placeWithLayer(0, 0) {
                        val rest = 1f - state.progress
                        translationX = -state.edge.dx * rest * p.width
                        translationY = -state.edge.dy * rest * p.height
                        if (state.edge == Edge.FADE) alpha = state.progress
                    }
                }
            }
            .background(background)
            .closeSwipes(state)
            .pointerInput(Unit) { detectTapGestures { state.editing = null } }
            .systemBarsPadding(),
    ) { content() }
}

@Composable
private fun HomeContent(state: HomeState, byKey: Map<String, AppEntry>, perform: (Action) -> Unit, listen: () -> Unit) {
    val s = LocalSettings.current
    val haptic = LocalHapticFeedback.current
    val widgets = LocalContext.current.app.widgets
    val revision by widgets.revision.collectAsStateWithLifecycle()
    val dock = remember(s.dock, s.folders, byKey, revision) { resolve(s.dock.orEmpty(), byKey, s.folders, widgets::label) }
    Column(
        Modifier.fillMaxSize()
            .pointerInput(s.doubleTap, s.haptics) {
                detectTapGestures(
                    onTap = { state.editing = null },
                    onDoubleTap = if (s.doubleTap == Action.NONE) null else { _ -> perform(s.doubleTap) },
                    onLongPress = {
                        if (s.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        state.popup = Popup.HomeMenu
                    },
                )
            }
            .systemBarsPadding(),
    ) {
        if (s.homeSearch) Box(Modifier.graphicsLayer { alpha = if (state.drag == null) 1f else 0f }) { SearchBar({ state.open(Panel.SEARCH) }, listen) }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (s.dockSide == DockSide.LEFT) SideDock(state, dock)
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 28.dp, end = 12.dp)) {
                Clock(state)
                FreeGrid(state, Area.HOME, byKey, Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp)) {
                    Label("Widget eklemek için boş yere basılı tut", Modifier.align(Alignment.Center), size = 14, color = Ink.soft, align = TextAlign.Center)
                }
            }
            if (s.dockSide == DockSide.RIGHT) SideDock(state, dock)
        }
        if (s.dockSide == DockSide.BOTTOM) BottomDock(state, dock)
    }
}

@Composable
fun SearchBar(onClick: () -> Unit, listen: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 12.dp)
        .height(48.dp).clip(RoundedCornerShape(16.dp)).background(Ink.field).clickable(onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
) {
    Glyph(Rounded.Search, null, Modifier.padding(start = 14.dp, end = 10.dp))
    Label("Ara", Modifier.weight(1f), size = 17)
    IconButton(Rounded.Mic, "Sesle ara", onClick = listen)
}

@Composable
private fun Clock(state: HomeState) {
    val s = LocalSettings.current
    if (!s.homeClock && !s.homeDate) return
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Dakikada bir ve yalnızca ekran görünürken uyanır.
    LifecycleStartEffect(Unit) {
        now = System.currentTimeMillis()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { now = System.currentTimeMillis() }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    val time = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    Column(Modifier.padding(top = 28.dp)) {
        if (s.homeClock) BasicText(
            SimpleDateFormat(time, TR).format(Date(now)),
            Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                onClickLabel = "Alarmları aç", onLongClickLabel = "Boyutu değiştir", onLongClick = { state.popup = Popup.ClockMenu },
            ) { context.open(Intent(AlarmClock.ACTION_SHOW_ALARMS)) },
            style = TextStyle(color = Ink.text, fontSize = s.clockSize.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        if (s.homeDate) Label(
            SimpleDateFormat("EEEE, d MMM", TR).format(Date(now)),
            Modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(
                onClickLabel = "Takvimi aç", onLongClickLabel = "Boyutu değiştir", onLongClick = { state.popup = Popup.ClockMenu },
            ) {
                context.open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("$now").build()))
            },
            size = s.dateSize, lines = 1,
        )
    }
}

@Composable
private fun SideDock(state: HomeState, items: List<Item>) = BoxWithConstraints(
    Modifier.width((LocalSettings.current.dockIcon + 28).dp).fillMaxHeight().padding(vertical = 12.dp).zone(state, Zone.DOCK),
    // Uygulama sayısı ne olursa olsun sütun dikeyde ortada durur.
    contentAlignment = Alignment.Center,
) {
    val s = LocalSettings.current
    val button = if (s.dockListButton) 1 else 0
    // Çok uygulama eklenirse kaydırma yerine aralık ve ikon küçülür.
    fun pitchFor(count: Int) = min((s.dockIcon + 8).dp, maxHeight / count.coerceAtLeast(1))
    val density = LocalDensity.current
    val slots = arranged(state, Zone.DOCK, Place.DOCK, items) { at, count ->
        val area = state.zones[Zone.DOCK]!!.box()
        val pitch = with(density) { pitchFor(count + button).toPx() }
        ((at.y - area.center.y) / pitch + (count + button) / 2f).toInt()
    }
    val pitch = pitchFor(slots.size + button)
    val icon = min(s.dockIcon.dp, pitch - 4.dp)
    Column(Modifier.fillMaxWidth()) {
        slots.forEach { DockSlot(state, it, icon, Modifier.fillMaxWidth().height(pitch)) }
        if (s.dockListButton) ListButton(state, icon, Modifier.fillMaxWidth().height(pitch))
    }
}

@Composable
private fun BottomDock(state: HomeState, items: List<Item>) = BoxWithConstraints(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).zone(state, Zone.DOCK),
) {
    val s = LocalSettings.current
    val button = if (s.dockListButton) 1 else 0
    val perRow = (maxWidth / (s.dockIcon + 12).dp).toInt().coerceIn(1, 7)
    val slots = arranged(state, Zone.DOCK, Place.DOCK, items) { at, count ->
        gridIndex(state.zones[Zone.DOCK]!!.box(), at, minOf(perRow, count + button), count + button)
    }
    Column(Modifier.heightIn(min = (s.dockIcon + 12).dp)) {
        (0 until slots.size + button).chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { i ->
                    val m = Modifier.width((s.dockIcon + 12).dp).height((s.dockIcon + 12).dp)
                    if (i == slots.size) ListButton(state, s.dockIcon.dp, m) else DockSlot(state, slots[i], s.dockIcon.dp, m)
                }
            }
        }
    }
}

@Composable
private fun DockSlot(state: HomeState, item: Item?, icon: Dp, modifier: Modifier) =
    if (item == null) Box(modifier, Alignment.Center) { Gap(Modifier.size(icon)) }
    else if (item is Item.Live) LiveCell(state, item, modifier, Place.DOCK)
    else Tappable(state, item, modifier.semantics { contentDescription = item.title }, Place.DOCK) { ItemIcon(item, icon) }

/** Bırakılınca öğenin geleceği boşluk. */
@Composable
fun Gap(modifier: Modifier) = Box(modifier.background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp)))

@Composable
private fun ListButton(state: HomeState, icon: Dp, modifier: Modifier) = Box(
    modifier.clickable { state.open(Panel.LIST) }, contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(icon).background(Ink.field, RoundedCornerShape(50)), Alignment.Center) {
        Glyph(Rounded.Apps, "Bütün uygulamalar", size = icon * 0.6f)
    }
}

val Item.title: String
    get() = when (this) {
        is Item.Single -> entry.label
        is Item.Group -> folder.name
        is Item.Live -> label
    }

@Composable
fun ItemIcon(item: Item, size: Dp) = when (item) {
    is Item.Single -> AppIcon(item.entry, size)
    is Item.Live -> WidgetPreview(item.id, size)
    is Item.Group -> Column(
        Modifier.size(size).background(Ink.field, RoundedCornerShape(size * 0.28f)).padding(size * 0.12f),
        verticalArrangement = Arrangement.spacedBy(size * 0.06f),
    ) {
        item.apps.take(4).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(size * 0.06f)) { row.forEach { AppIcon(it, size * 0.35f) } }
        }
    }
}

/** Dokununca açar, basılı tutunca menüsünü gösterir, sürükleyince taşınır. Açılış animasyonu ikonun yerinden büyür. */
@Composable
fun Tappable(state: HomeState, item: Item, modifier: Modifier, from: Place, content: @Composable () -> Unit) {
    val app = LocalContext.current.app
    val view = LocalView.current
    val haptics = LocalSettings.current.haptics
    val haptic = LocalHapticFeedback.current
    val locked = LocalSettings.current.lockWidgets
    val hold by rememberUpdatedState {
        if (haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        state.popup = when (item) {
            is Item.Single -> Popup.AppMenu(item.entry)
            is Item.Group -> Popup.FolderView(item.folder.id)
            is Item.Live -> Popup.LiveMenu(item)
        }
    }
    val pull by rememberUpdatedState { if (!locked) state.startDrag(item, from) }
    val speed = LocalSettings.current.speed
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        modifier.onPlaced { place[0] = it }.semantics { onLongClick("Menü") { hold(); true } }.clickable(
            onClick = {
                when (item) {
                    is Item.Group -> state.popup = Popup.FolderView(item.folder.id)
                    is Item.Single -> {
                        val r = place[0]?.takeIf { it.isAttached }?.boundsInWindow()?.let {
                            Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
                        }
                        app.apps.launch(item.entry, r, launchOptions(view, r, speed))
                    }
                    is Item.Live -> hold() // Yalnızca sağlayıcısı kalmamış widget buraya düşer
                }
            },
        ).holdOrDrag(item.key, { hold() }, { pull() }),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun launchOptions(view: View, r: Rect?, speed: Speed): Bundle = when {
    speed == Speed.OFF || r == null -> ActivityOptions.makeCustomAnimation(view.context, 0, 0)
    else -> ActivityOptions.makeClipRevealAnimation(view, r.left, r.top, r.width(), r.height())
}.toBundle()

/** Izgaralarda ikon + ad. [icon] verilirse hücre dardır, kenar boşluğu da azalır. */
@Composable
fun Tile(state: HomeState, item: Item?, modifier: Modifier = Modifier, from: Place = Place.LIST, icon: Dp? = null) {
    val s = LocalSettings.current
    if (item == null) return Box(modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { Gap(Modifier.size(s.iconSize.dp)) }
    if (item is Item.Live) return LiveCell(state, item, modifier.fillMaxWidth().padding(top = 8.dp).height(LIVE_HEIGHT.dp), from)
    Tappable(state, item, modifier.fillMaxWidth(), from) {
        Column(Modifier.padding(vertical = if (icon == null) 8.dp else 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ItemIcon(item, icon ?: s.iconSize.dp)
            if (s.labels) {
                Spacer(Modifier.height(5.dp))
                Label(item.title, Modifier.padding(horizontal = 4.dp), size = 12, lines = 1, align = TextAlign.Center)
            }
        }
    }
}
