package io.github.orkuntarlaci.sade

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Panel { LIST, FAVORITES, SIDE, WIDGETS, SEARCH }

/** Panelin girdiği kenar. (dx, dy): açılırken parmağın gittiği yön. */
enum class Edge(val dx: Int, val dy: Int) {
    BOTTOM(0, -1), TOP(0, 1), LEFT(1, 0), RIGHT(-1, 0), FADE(0, 0);

    fun along(x: Float, y: Float) = x * dx + y * dy

    companion object {
        fun of(o: Offset) = when {
            abs(o.x) > abs(o.y) -> if (o.x > 0) LEFT else RIGHT
            else -> if (o.y > 0) TOP else BOTTOM
        }
    }
}

sealed interface Popup {
    data class AppMenu(val entry: AppEntry) : Popup
    data class LiveMenu(val item: Item.Live) : Popup
    data class FolderView(val id: String) : Popup
    data object AddToTop : Popup
    data object TopMenu : Popup
    data object TopGrid : Popup
    data object HomeMenu : Popup
    data object ClockMenu : Popup
}

/** Bırakılan panelin en düşük hızı, ekran/saniye. */
private const val KICK = 5f

/** Ana ekranda hangi panelin ne kadar açık olduğunu tutar. Parmak izlenirken yeniden çizim dışında iş yapılmaz. */
@Stable
class HomeState(private val scope: CoroutineScope, private val speed: () -> Speed) {
    var panel by mutableStateOf<Panel?>(null)
        private set
    var edge by mutableStateOf(Edge.BOTTOM)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    /** Açık kalacak panel; kapanma animasyonu sürerken null olur. */
    var active by mutableStateOf<Panel?>(null)
        private set
    var popup by mutableStateOf<Popup?>(null)
    var drag by mutableStateOf<Drag?>(null)
    var finger = Offset.Zero
    val zones = HashMap<Zone, LayoutCoordinates>()
    val slots = HashMap<Zone, Slots>()
    /** Serbest ızgaralarda sürüklenenin konacağı yer; ızgara çizilince atanır. */
    val spots = HashMap<Zone, (Drag) -> WidgetItem?>()
    var editing by mutableStateOf<Int?>(null)
    var query by mutableStateOf("")
    var size = IntSize(1, 1)

    private var settling: Job? = null
    private var wasOpen = false
    /** Açık panel bırakıldığı an kapanır; [grabOpen] listeyi başa sararken bunu kapatır. */
    private var easy = false

    private fun extent() = (if (edge.dx != 0) size.width else size.height).coerceAtLeast(1).toFloat()

    fun open(target: Panel, from: Edge = defaultEdge(target)) {
        grab(target, from)
        animateTo(1f, 0f)
    }

    fun close() {
        if (panel != null) animateTo(0f, 0f)
    }

    fun startDrag(item: Item, from: Place) {
        popup = null
        editing = null
        drag = Drag(item, from, finger)
        // Sıralanabilen panellerde kal; diğerlerinden doğrudan ana ekrana geç.
        if (from != Place.SIDE && from != Place.FAVORITES) close()
    }

    /** Parmağın altındaki bırakma alanı. */
    fun zone(): Zone? {
        val at = drag?.at ?: return null
        val open = when (active) {
            Panel.SIDE -> listOf(Zone.TO_HOME, Zone.SECOND, Zone.SIDE)
            Panel.FAVORITES -> listOf(Zone.TO_HOME, Zone.SECOND, Zone.FAVORITES)
            null -> listOf(Zone.PIN, Zone.SECOND, Zone.DOCK, Zone.HOME)
            else -> emptyList()
        }
        return open.firstOrNull { z -> (drag?.armed == true || z !in pills) && over(z, at) }
    }

    private val pills = listOf(Zone.TO_HOME, Zone.SECOND, Zone.PIN)
    private fun over(z: Zone, at: Offset) = zones[z]?.takeIf { it.isAttached }?.box()?.contains(at) == true
    /** Kutular henüz çizilmediyse üstündeymiş gibi davranır. */
    fun overPills(at: Offset) = pills.none { zones[it]?.isAttached == true } || pills.any { over(it, at) }

    fun closeAll() {
        drag = null
        popup = null
        editing = null
        close()
    }

    fun grab(target: Panel, from: Edge) {
        settling?.cancel()
        if (panel != target) progress = 0f
        panel = target
        edge = from
        wasOpen = false
        easy = false
    }

    /** [easy]: en ufak itiş kapatmaya yeter. Listeyi başa sararken artan hareket paneli kapatmasın diye orada false. */
    fun grabOpen(easy: Boolean = true) {
        settling?.cancel()
        wasOpen = true
        this.easy = easy
    }

    fun dragBy(x: Float, y: Float) {
        progress = (progress + edge.along(x, y) / extent()).coerceIn(0f, 1f)
    }

    /** [back]: parmak bırakılmadan başladığı yere döndü, kullanıcı vazgeçti. */
    fun release(vx: Float, vy: Float, back: Boolean = false) {
        val v = edge.along(vx, vy) / extent()
        val open = when {
            easy -> back
            v > 0.7f -> true
            v < -0.7f -> false
            else -> progress > if (wasOpen) 0.75f else 0.25f
        }
        animateTo(if (open) 1f else 0f, v)
    }

    private fun animateTo(target: Float, velocity: Float) {
        active = if (target == 1f) panel else null
        settling?.cancel()
        settling = scope.launch {
            val stiffness = speed().stiffness
            // Durduğu yerden ağır ağır kalkmasın: hedefe doğru en az bu hızla başlar. Kenara değdiği an biter.
            val start = if (target == 1f) velocity.coerceAtLeast(KICK) else velocity.coerceAtMost(-KICK)
            if (stiffness > 0f) Animatable(progress, 0.002f).apply { updateBounds(0f, 1f) }
                .animateTo(target, spring(Spring.DampingRatioNoBouncy, stiffness, 0.002f), start) { progress = value }
            progress = target
            if (target == 0f) {
                panel = null
                query = ""
            }
        }
    }

    private fun defaultEdge(p: Panel) = when (p) {
        Panel.LIST -> Edge.BOTTOM
        Panel.FAVORITES -> Edge.TOP
        Panel.SIDE -> Edge.LEFT
        Panel.WIDGETS -> Edge.RIGHT
        Panel.SEARCH -> Edge.FADE
    }
}

/**
 * Bir yöne sürüklemeyi izler. [begin] true dönerse hareket bizimdir;
 * dönmezse içerideki kaydırılabilir öğelere bırakılır.
 */
private suspend fun PointerInputScope.trackSwipes(state: HomeState, begin: (Edge) -> Boolean) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val tracker = VelocityTracker()
    // Panel parmakla birlikte kaydığı için konumlar ona göre değişir; hız yalnız farkların toplamından ölçülür.
    tracker.addPosition(down.uptimeMillis, Offset.Zero)
    var mine = false
    var total = Offset.Zero
    val first = awaitTouchSlopOrCancellation(down.id) { change, over ->
        val edge = Edge.of(over)
        if (begin(edge)) {
            mine = true
            total = Offset(edge.dx.toFloat(), edge.dy.toFloat()) * viewConfiguration.touchSlop + over
            tracker.addPosition(change.uptimeMillis, total)
            state.dragBy(over.x, over.y)
            change.consume()
        }
    }
    if (first == null || !mine) return@awaitEachGesture
    drag(first.id) {
        val d = it.positionChange()
        total += d
        tracker.addPosition(it.uptimeMillis, total)
        state.dragBy(d.x, d.y)
        it.consume()
    }
    val v = tracker.calculateVelocity()
    state.release(v.x, v.y, back = state.edge.along(total.x, total.y) >= 0f)
}

/** Ana ekranın dört yöne kaydırması. */
fun Modifier.homeSwipes(state: HomeState, action: (Edge) -> Action, perform: (Action) -> Unit) = pointerInput(state) {
    trackSwipes(state) { edge ->
        if (state.drag != null || state.popup != null || state.editing != null || state.active != null) return@trackSwipes false
        when (val a = action(edge)) {
            Action.LIST -> state.grab(Panel.LIST, edge)
            Action.FAVORITES -> state.grab(Panel.FAVORITES, edge)
            Action.SIDE -> state.grab(Panel.SIDE, edge)
            Action.WIDGETS -> state.grab(Panel.WIDGETS, edge)
            else -> {
                perform(a)
                return@trackSwipes false
            }
        }
        true
    }
}

/** Açık paneli geldiği yöne doğru iterek kapatma. Liste en baştayken de çalışır. */
@Composable
fun Modifier.closeSwipes(state: HomeState): Modifier {
    val connection = remember(state) {
        object : NestedScrollConnection {
            private var pulling = false
            private var scrolled = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!pulling || source != NestedScrollSource.UserInput) return Offset.Zero
                state.dragBy(available.x, available.y)
                if (state.progress >= 1f) pulling = false
                return available
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.getDistance() > 0.5f) scrolled = true
                if (state.edge == Edge.FADE && available.y > 0f && !scrolled && state.active != null) {
                    state.close()
                    return available
                }
                if (state.edge.along(available.x, available.y) >= 0f) return Offset.Zero
                if (!pulling) state.grabOpen(easy = !scrolled)
                pulling = true
                state.dragBy(available.x, available.y)
                return available
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                scrolled = false
                if (!pulling) return Velocity.Zero
                pulling = false
                state.release(available.x, available.y)
                return available
            }
        }
    }
    return nestedScroll(connection).pointerInput(state) {
        trackSwipes(state) { edge ->
            // Arama bir kenardan gelmez; aşağı ya da yukarı itince kapanır.
            if (state.edge == Edge.FADE && edge.dy != 0 && state.popup == null) {
                state.close()
                return@trackSwipes false
            }
            val closing = edge.dx == -state.edge.dx && edge.dy == -state.edge.dy && state.edge != Edge.FADE
            if (closing && state.editing == null) {
                state.grabOpen()
                true
            } else false
        }
    }
}
