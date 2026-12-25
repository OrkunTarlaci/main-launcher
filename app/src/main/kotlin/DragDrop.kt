package io.github.orkuntarlaci.sade

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Sürüklenen şeyin alındığı yer. LIST: liste, arama ve klasör içi; oradan alınan kopyalanır. */
enum class Place { LIST, DOCK, HOME, SIDE, FAVORITES }

enum class Zone { PIN, SECOND, TO_HOME, DOCK, HOME, SIDE, FAVORITES }

@Stable
class Drag(val item: Item, val from: Place, start: Offset) {
    var at by mutableStateOf(start)
    /** Üst sıradaki uygulama kutuların altından alınır; parmak bir kez çıkmadan kutular çalışmaz. */
    var armed by mutableStateOf(false)
}

/** Sıralı bir bırakma alanı: sürüklenen dışındaki öğeler ve parmağın denk geldiği sıra. */
class Slots(val keys: List<String>, val index: (Offset) -> Int)

/**
 * Parmağı kökten izler. Sürükleme başlayınca kaynağın bulunduğu panel kapanabilir;
 * hareket yine de kesilmez, çünkü olaylar önce buraya gelir.
 */
fun Modifier.dragHost(state: HomeState, drop: () -> Unit) = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
            state.finger = change.position
            val drag = state.drag ?: continue
            when {
                change.isConsumed -> state.drag = null // sistem dokunuşu iptal etti
                change.pressed -> {
                    drag.at = change.position
                    if (!drag.armed && !state.overPills(drag.at)) drag.armed = true
                }
                else -> drop()
            }
            change.consume()
        }
    }
}

/** Basılı tutunca [onHold]; parmak kalkmadan kaydırılırsa [onDrag]. */
fun Modifier.holdOrDrag(key: Any, onHold: () -> Unit, onDrag: () -> Unit) = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        onHold()
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            val moved = (change.position - held.position).getDistance() > viewConfiguration.touchSlop
            change.consume()
            if (!change.pressed) break
            if (moved) {
                onDrag()
                break
            }
        }
    }
}

fun Modifier.zone(state: HomeState, zone: Zone) = onPlaced { state.zones[zone] = it }

fun LayoutCoordinates.box() = Rect(positionInRoot(), size.toSize())

/**
 * Sürükleme sırasında sıralı bir alanın görünümü: üzerine gelinen yerde boşluk açılır.
 * Boşluk null ile gösterilir.
 */
@Composable
fun arranged(state: HomeState, zone: Zone, home: Place, items: List<Item>, index: (Offset, count: Int) -> Int): List<Item?> {
    val key = state.drag?.item?.key
    val rest = remember(items, key) { items.filter { it.key != key } }
    val gap by remember(rest, zone) {
        derivedStateOf { state.drag?.takeIf { state.zone() == zone }?.let { index(it.at, rest.size + 1).coerceIn(0, rest.size) } }
    }
    state.slots[zone] = Slots(rest.map { it.key }) { index(it, rest.size + 1).coerceIn(0, rest.size) }
    val at = gap
    return when {
        at != null -> rest.take(at) + null + rest.drop(at)
        state.drag?.from == home -> rest
        else -> items
    }
}

/** Izgara düzenindeki bir alanda parmağın denk geldiği sıra. */
fun gridIndex(area: Rect, at: Offset, columns: Int, count: Int): Int {
    val rows = (count + columns - 1) / columns
    val column = ((at.x - area.left) / area.width * columns).toInt().coerceIn(0, columns - 1)
    val row = ((at.y - area.top) / area.height * rows).toInt().coerceIn(0, rows - 1)
    return row * columns + column
}

@Composable
fun DragLayer(state: HomeState) {
    val drag = state.drag ?: return
    val size = (LocalSettings.current.iconSize * 1.2f).dp
    val half = with(LocalDensity.current) { size.toPx() / 2 }
    val inPanel = state.active != null
    val zone by remember(drag) { derivedStateOf { state.zone() } }
    // Yanından geçerken kapanmasın, üstünde biraz beklenince ana ekrana dönülür.
    LaunchedEffect(drag, zone) {
        if (zone == Zone.TO_HOME) {
            delay(300)
            state.close()
        }
    }
    // Üst panel ekranı doldurur; kutular ilk satırı olabildiğince az örtsün.
    val slim = state.active == Panel.FAVORITES
    Row(
        Modifier.zIndex(2f).fillMaxWidth().statusBarsPadding().padding(start = 28.dp, end = 28.dp, top = if (slim) 0.dp else 12.dp)
            .height(if (slim) 40.dp else 56.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (inPanel) {
            Pill("Ana ekrana götür", zone == Zone.TO_HOME, Modifier.weight(1f).zone(state, Zone.TO_HOME))
            Pill("Kaldır", zone == Zone.SECOND, Modifier.weight(1f).zone(state, Zone.SECOND))
        }
        else {
            Pill("Üst panel", zone == Zone.PIN, Modifier.weight(1f).zone(state, Zone.PIN))
            val second = if (drag.from == Place.DOCK || drag.from == Place.HOME) "Kaldır" else "Yan panel"
            Pill(second, zone == Zone.SECOND, Modifier.weight(1f).zone(state, Zone.SECOND))
        }
    }
    Box(Modifier.zIndex(3f).offset { IntOffset((drag.at.x - half).roundToInt(), (drag.at.y - half).roundToInt()) }) { ItemIcon(drag.item, size) }
}

@Composable
private fun Pill(text: String, on: Boolean, modifier: Modifier) = Box(
    modifier.fillMaxHeight().background(if (on) Ink.accent else Ink.field, RoundedCornerShape(18.dp))
        .border(1.dp, if (on) Ink.accent else Ink.line, RoundedCornerShape(18.dp)),
    Alignment.Center,
) { Label(text, size = 15, color = if (on) Ink.header else Ink.text, lines = 1) }

fun Context.tell(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

/** Bırakılan öğeyi yeni yerine yazar. Sütundan ve ana ekrandan alınan taşınır, listeden alınan eklenir. */
fun App.drop(state: HomeState) {
    val drag = state.drag ?: return
    val key = drag.item.key
    val zone = state.zone()
    val slots = state.slots[zone]
    val before = slots?.let { it.keys.getOrNull(it.index(drag.at)) }
    val inPanel = state.active != null
    val spot = if (zone == Zone.HOME || zone == Zone.FAVORITES) state.spots[zone]?.invoke(drag) else null
    state.drag = null
    widgetIdOf(key)?.let { return dropLive(it, drag.from, inPanel, zone, before, spot) }

    fun leave() {
        if (drag.from == Place.DOCK) settings.update { it.copy(dock = it.dock.orEmpty() - key) }
        if (drag.from == Place.HOME) widgets.removeApp(key, Area.HOME)
    }
    when (zone) {
        Zone.DOCK -> {
            if (drag.from == Place.HOME) leave()
            settings.update { it.copy(dock = moveBefore(it.dock.orEmpty(), key, before)) }
        }
        Zone.HOME -> if (spot == null) tell("Ana ekranda yer yok") else {
            if (drag.from == Place.DOCK) leave()
            widgets.removeApp(key, Area.HOME)
            widgetItems.update { it + spot }
        }
        Zone.PIN -> {
            if (widgets.placeApp(key, Area.TOP)) {
                leave()
                tell("Üst panele eklendi")
            } else tell("Üst panelde yer yok")
        }
        Zone.SECOND -> if (inPanel) {
            if (drag.from == Place.SIDE) settings.update { it.copy(side = it.side.orEmpty() - key) } else widgets.removeApp(key, Area.TOP)
        } else if (drag.from == Place.DOCK || drag.from == Place.HOME) leave() else {
            settings.update { it.copy(side = moveBefore(it.side.orEmpty(), key, null)) }
            tell("Yan panele eklendi")
        }
        Zone.SIDE -> settings.update { it.copy(side = moveBefore(it.side.orEmpty(), key, before)) }
        Zone.FAVORITES -> if (spot == null) tell("Üst panelde yer yok") else {
            widgets.removeApp(key, Area.TOP)
            widgetItems.update { it + spot }
        }
        Zone.TO_HOME, null -> Unit
    }
    apps.releaseUnused()
}

/** Widget tek yerde durabilir; bu yüzden kopyalanmaz, hep taşınır. */
private fun App.dropLive(id: Int, from: Place, inPanel: Boolean, zone: Zone?, before: String?, spot: WidgetItem?) {
    val key = widgetKey(id)
    when (zone) {
        Zone.DOCK -> if (widgets.info(id)?.let(widgets::fitsDock) != true) tell("Bu widget sütuna sığmıyor")
        else settings.update { v -> v.without(key).let { it.copy(dock = moveBefore(v.dock.orEmpty(), key, before)) } }
        Zone.SIDE -> settings.update { v -> v.without(key).let { it.copy(side = moveBefore(v.side.orEmpty(), key, before)) } }
        Zone.PIN -> tell(if (widgets.release(id, Area.TOP)) "Üst panele eklendi" else "Üst panelde yer yok")
        Zone.HOME -> if (spot == null) tell("Ana ekranda yer yok") else {
            widgetItems.update { all -> all.filter { it.id != id } + spot }
            settings.update { it.without(key) }
        }
        Zone.SECOND -> if (inPanel || from == Place.DOCK) widgets.remove(id)
        else settings.update { v -> v.without(key).let { it.copy(side = it.side.orEmpty() + key) } }
        else -> Unit
    }
}
