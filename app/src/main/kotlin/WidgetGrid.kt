package io.github.orkuntarlaci.sade

import android.appwidget.AppWidgetProviderInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

/** Uygulama ve widget'ların istenen yere konduğu alan: ana ekran ve üst panel. */
@Composable
fun FreeGrid(
    state: HomeState, area: Area, byKey: Map<String, AppEntry>, modifier: Modifier, empty: @Composable BoxScope.() -> Unit,
) {
    val zone = if (area == Area.HOME) Zone.HOME else Zone.FAVORITES
    val place = if (area == Area.HOME) Place.HOME else Place.FAVORITES
    BoxWithConstraints(modifier.zone(state, zone)) {
        val app = LocalContext.current.app
        val s = LocalSettings.current
        val stored by app.widgetItems.flow.collectAsStateWithLifecycle()
        // Ana ekranda hücre karedir; üst panelde seçilen sütun ve satırlar alanı tam doldurur.
        val columns = if (area == Area.HOME) HOME_COLUMNS else s.topColumns * APP_CELLS
        val side = maxWidth / columns
        val rows = if (area == Area.HOME) (maxHeight / side).toInt().coerceAtLeast(1) else s.topRows * APP_CELLS
        val cell = DpSize(side, if (area == Area.HOME) side else maxHeight / rows)
        val px = with(LocalDensity.current) { Offset(cell.width.toPx(), cell.height.toPx()) }
        val items = remember(stored, rows, columns, byKey, s.folders) {
            if (area == Area.HOME) app.widgets.homeRows = rows
            app.widgets.live().filter { it.area == area }
        }
        SideEffect {
            if (area == Area.HOME) app.widgets.homeCell = side.value else {
                app.widgets.topCellWidth = cell.width.value
                app.widgets.topCellHeight = cell.height.value
            }
            state.spots[zone] = { drag ->
                state.zones[zone]?.takeIf { it.isAttached }?.box()?.let { box ->
                    val key = drag.item.key
                    val live = (drag.item as? Item.Live)?.let { l -> app.widgets.info(l.id)?.let { app.widgets.sized(l.id, it, area) } }
                    val w = live?.w ?: APP_CELLS
                    val h = live?.h ?: APP_CELLS
                    val x = ((drag.at.x - box.left) / px.x - w / 2f).roundToInt()
                    val y = ((drag.at.y - box.top) / px.y - h / 2f).roundToInt()
                    val others = app.widgets.live().filter { it.area != area || it.app != key }
                    val wanted = live?.copy(x = x, y = y) ?: WidgetItem(app.widgets.newAppId(), area, x, y, APP_CELLS, APP_CELLS, key)
                    // Uygulamalar hizalı dursun: üst panelde sütunlara, ana ekranda yarım ikon adımına.
                    val step = if (area == Area.TOP && live == null) APP_CELLS else APP_CELLS / 2
                    nearestFree(wanted, others, columns, rows, step) ?: nearestFree(wanted, others, columns, rows)
                }
            }
        }
        // Düzenlenen widget ve çubuğu uygulamaların önünde dursun.
        WidgetGrid(state, items, cell, Modifier.zIndex(if (state.editing != null) 1f else 0f))
        // Sık dizilince ikon, adıyla birlikte hücresine sığacak kadar küçülür.
        val icon = if (area == Area.HOME) null
        else minOf(s.iconSize.dp, cell.width * APP_CELLS - 8.dp, cell.height * APP_CELLS - if (s.labels) 32.dp else 10.dp).coerceAtLeast(24.dp)
        items.filter { it.app != null }.forEach { i ->
            val item = remember(i.app, byKey, s.folders) { resolve(listOf(i.app!!), byKey, s.folders).firstOrNull() }
            if (item != null && !(state.drag?.from == place && state.drag?.item?.key == i.app)) Box(
                Modifier.offset(cell.width * i.x, cell.height * i.y).size(cell.width * i.w, cell.height * i.h), Alignment.Center,
            ) { Tile(state, item, from = place, icon = icon) }
        }
        val spot by remember { derivedStateOf { state.drag?.takeIf { state.zone() == zone }?.let { state.spots[zone]?.invoke(it) } } }
        spot?.let { Gap(Modifier.offset(cell.width * it.x, cell.height * it.y).size(cell.width * it.w, cell.height * it.h).padding(4.dp)) }
        if (items.isEmpty() && state.drag == null) empty()
    }
}

/** Serbest alana konan uygulamanın kenarı, hücre. */
const val APP_CELLS = 6

@Composable
fun WidgetPage(state: HomeState, add: () -> Unit) {
    val app = LocalContext.current.app
    val items by app.widgetItems.flow.collectAsStateWithLifecycle()
    val mine = items.filter { it.area == Area.PAGE }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = maxWidth / PAGE_COLUMNS
            SideEffect { app.widgets.pageCell = cell.value }
            // Düzenlerken altta boş satır bırak ki aşağı da taşınabilsin.
            val extra = if (state.editing != null) 12 else 0
            WidgetGrid(state, mine, DpSize(cell, cell), Modifier.fillMaxWidth().height(cell * ((mine.maxOfOrNull { it.y + it.h } ?: 0) + extra)))
        }
        if (mine.isEmpty()) Label(
            "Takvim, hava durumu, müzik gibi widget'ları buraya diz.",
            Modifier.padding(top = 200.dp, start = 32.dp, end = 32.dp), size = 16, color = Ink.soft, align = TextAlign.Center,
        )
        Button("Widget ekle", Modifier.padding(vertical = 20.dp), onClick = add)
    }
}

@Composable
private fun WidgetGrid(state: HomeState, items: List<WidgetItem>, cell: DpSize, modifier: Modifier = Modifier) {
    val app = LocalContext.current.app
    val revision by app.widgets.revision.collectAsStateWithLifecycle()
    Box(modifier) {
        items.filter { it.app == null }.forEach { item -> key(item.id) { PlacedWidget(state, item, cell, revision) } }
    }
}

@Composable
private fun PlacedWidget(state: HomeState, item: WidgetItem, cell: DpSize, revision: Int) {
    val context = LocalContext.current
    val app = context.app
    val locked = LocalSettings.current.lockWidgets
    val info = remember(item.id, revision) { app.widgets.info(item.id) }
    val editing = state.editing == item.id
    val px = with(LocalDensity.current) { Offset(cell.width.toPx(), cell.height.toPx()) }
    // Parmak izlenirken yalnızca bu widget'ın yeri ve boyu oynar, kayıt bırakınca yapılır.
    var move by remember { mutableStateOf(Offset.Zero) }
    var pull by remember { mutableStateOf(Rect.Zero) }
    val current by rememberUpdatedState(item)
    fun target() = current.let { it.copy(x = it.x + (move.x / px.x).roundToInt(), y = it.y + (move.y / px.y).roundToInt()) }
    fun drop() {
        if (!app.widgets.move(target())) context.tell("Burada yer yok")
        move = Offset.Zero
    }
    val moving by remember { derivedStateOf { move != Offset.Zero } }
    if (moving) {
        val wanted by remember(px) { derivedStateOf { target() } }
        val spot = remember(wanted) { app.widgets.plan(wanted)?.first() }
        if (spot != null) Gap(Modifier.offset(cell.width * spot.x, cell.height * spot.y).size(cell.width * spot.w, cell.height * spot.h).padding(WIDGET_GAP.dp))
    }

    Box(
        Modifier
            .zIndex(if (editing) 1f else 0f)
            .offset { IntOffset((item.x * px.x + move.x + pull.left).roundToInt(), (item.y * px.y + move.y + pull.top).roundToInt()) }
            .size(
                with(LocalDensity.current) { (item.w * px.x - pull.left + pull.right).coerceAtLeast(MIN_CELLS * px.x).toDp() },
                with(LocalDensity.current) { (item.h * px.y - pull.top + pull.bottom).coerceAtLeast(MIN_CELLS * px.y).toDp() },
            )
            .padding(WIDGET_GAP.dp),
    ) {
        if (info == null) Box(
            Modifier.fillMaxSize().background(Ink.field, RoundedCornerShape(16.dp))
                .pointerInput(item.id) { detectTapGestures(onLongPress = { state.editing = item.id }) },
            Alignment.Center,
        ) { Label("Widget artık kullanılamıyor", color = Ink.soft, size = 13, align = TextAlign.Center) }
        else AndroidView(
            factory = { app.widgets.host.createView(it, item.id, info) },
            modifier = Modifier.fillMaxSize(),
            update = {
                it as WidgetView
                it.onHold = if (locked) null else ({ state.editing = item.id })
                it.onDrag = { x, y -> move = Offset(x, y) }
                it.onDrop = { moved ->
                    if (moved) {
                        drop()
                        state.editing = null
                    } else move = Offset.Zero
                }
            },
        )

        if (editing) {
            Box(
                Modifier.fillMaxSize().border(1.5.dp, Ink.accent, RoundedCornerShape(16.dp)).pointerInput(item.id, px) {
                    detectDragGestures(
                        onDragCancel = { move = Offset.Zero },
                        onDragEnd = { drop() },
                    ) { change, d ->
                        change.consume()
                        move += d
                    }
                },
            )
            // Çubuk widget'ı kapatmasın: üstte yer varsa üstte, yoksa altta durur.
            val above = cell.height * item.y >= BAR
            val below = app.widgets.rowsOf(item.area).let { it == null || cell.height * (it - item.y - item.h) >= BAR }
            val bar = when {
                above -> Modifier.align(Alignment.TopCenter).offset(y = -BAR)
                below -> Modifier.align(Alignment.BottomCenter).offset(y = BAR)
                else -> Modifier.align(Alignment.Center)
            }
            if (!moving) EditBar(state, item, info, bar.wrapContentWidth(unbounded = true))
            Grip.entries.forEach { edge ->
                Box(
                    Modifier.align(edge.at).offset(edge.out.first.dp, edge.out.second.dp).size(40.dp)
                        .semantics { contentDescription = edge.title }
                        .pointerInput(item.id, px) {
                            detectDragGestures(
                                onDragCancel = { pull = Rect.Zero },
                                onDragEnd = {
                                    val c = current
                                    fun across(v: Float) = (v / px.x).roundToInt()
                                    fun down(v: Float) = (v / px.y).roundToInt()
                                    val area = c.area
                                    val to = stretch(
                                        c, across(pull.left), down(pull.top), across(pull.right), down(pull.bottom),
                                        app.widgets.columnsOf(area), app.widgets.rowsOf(area), MIN_CELLS,
                                    )
                                    if (to != c && !app.widgets.resize(c, to)) context.tell("Büyütmek için yer yok")
                                    pull = Rect.Zero
                                },
                            ) { change, d ->
                                change.consume()
                                pull = edge.pull(pull, d)
                            }
                        },
                    Alignment.Center,
                ) { Box(Modifier.size(edge.look.first.dp, edge.look.second.dp).background(Ink.accent, CircleShape)) }
            }
        }
    }
}

private val BAR = 56.dp

/** Boyutlandırma tutamaçları: dört kenar ve sağ alt köşe. */
private enum class Grip(
    val title: String, val at: Alignment, val out: Pair<Int, Int>, val look: Pair<Int, Int>, val pull: (Rect, Offset) -> Rect,
) {
    LEFT("Soldan boyutlandır", Alignment.CenterStart, -20 to 0, 6 to 28, { r, d -> r.copy(left = r.left + d.x) }),
    TOP("Üstten boyutlandır", Alignment.TopCenter, 0 to -20, 28 to 6, { r, d -> r.copy(top = r.top + d.y) }),
    RIGHT("Sağdan boyutlandır", Alignment.CenterEnd, 20 to 0, 6 to 28, { r, d -> r.copy(right = r.right + d.x) }),
    BOTTOM("Alttan boyutlandır", Alignment.BottomCenter, 0 to 20, 28 to 6, { r, d -> r.copy(bottom = r.bottom + d.y) }),
    CORNER("Köşeden boyutlandır", Alignment.BottomEnd, 14 to 14, 18 to 18, { r, d -> r.copy(right = r.right + d.x, bottom = r.bottom + d.y) }),
}

@Composable
private fun EditBar(state: HomeState, item: WidgetItem, info: AppWidgetProviderInfo?, modifier: Modifier) {
    val activity = LocalActivity.current
    val app = LocalContext.current.app
    Row(modifier.background(Ink.sheet, CircleShape)) {
        IconButton(Rounded.Delete, "Widget'ı sil", tint = Ink.dot) {
            state.editing = null
            app.widgets.remove(item.id)
        }
        fun move(to: Area, name: String) {
            if (app.widgets.moveTo(item, to)) state.editing = null else app.fail("$name bu boyuta yer yok")
        }
        if (item.area != Area.HOME) IconButton(Rounded.Home, "Ana ekrana taşı") { move(Area.HOME, "Ana ekranda") }
        if (item.area != Area.TOP) IconButton(Rounded.KeyboardArrowDown, "Üst panele taşı") { move(Area.TOP, "Üst panelde") }
        if (item.area != Area.PAGE) IconButton(Rounded.Widgets, "Widget sayfasına taşı") { move(Area.PAGE, "Widget sayfasında") }
        if (info != null && app.widgets.fitsSide(info)) IconButton(Rounded.ViewSidebar, "Yan panele taşı") {
            state.editing = null
            app.widgets.toSide(item.id)
        }
        val canConfigure = info?.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        if (canConfigure && activity != null) IconButton(Rounded.Settings, "Widget ayarları") {
            state.editing = null
            runCatching { app.widgets.host.startAppWidgetConfigureActivityForResult(activity, item.id, 0, HomeActivity.RECONFIGURE, null) }
                .onFailure { app.fail("Widget ayarları açılamadı", it) }
        }
    }
}
