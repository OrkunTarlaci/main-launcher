package io.github.orkuntarlaci.sade

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

const val HOME_COLUMNS = 24
const val PAGE_COLUMNS = 24
/** Bir widget en az bu kadar hücre olur; daha küçüğü parmakla tutulmuyor. */
const val MIN_CELLS = 3
/** Yan panelde uygulama gibi duran widget'ın boyu, dp. */
const val LIVE_HEIGHT = 88

/** Widget kimliklerini, yerlerini ve güncelleme dinleyicisini yönetir. */
class Widgets(private val app: App) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(app)
    private val changes = MutableStateFlow(0)
    /** Sağlayıcı güncellenince ya da kaldırılınca artar. */
    val revision = changes.asStateFlow()

    /** Ekran ölçülünce yazılır; yeni widget'ın boyunu hücreye çevirmek için gerekir. */
    var homeRows = 36
    var homeCell = 11.7f
    var pageCell = 14.3f
    var topCellWidth = 14.3f
    var topCellHeight = 14.3f

    val host = object : AppWidgetHost(app, 1024) {
        override fun onCreateView(context: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = WidgetView(context)
        override fun onProviderChanged(id: Int, info: AppWidgetProviderInfo?) {
            super.onProviderChanged(id, info)
            changes.value++
        }
        override fun onProvidersChanged() { changes.value++ }
    }

    // Çok sayıda widget'ta sistem bazen TransactionTooLarge fırlatır; launcher bununla düşmemeli.
    fun start() { runCatching { host.startListening() } }
    fun stop() { runCatching { host.stopListening() } }

    /** Ekranda görünen yerleşim. Kaldırılmış uygulamanın yeri başkasını engellemesin. */
    fun live(): List<WidgetItem> {
        val apps = app.apps.all.value + app.apps.pinned.value
        val folders = app.settings.value.folders
        val present = app.widgetItems.value.filter { i ->
            i.app == null || apps.any { it.key == i.app } || folders.any { FOLDER_PREFIX + it.id == i.app }
        }
        val s = app.settings.value
        return settle(settle(present, HOME_COLUMNS, homeRows), s.topColumns * APP_CELLS, s.topRows * APP_CELLS, Area.TOP, APP_CELLS)
    }

    /** Üst panelin sütun ve satır sayısı. Paneldekiler sığmıyorsa değiştirmez, false döner. */
    fun topGrid(columns: Int, rows: Int): Boolean {
        val old = app.settings.value
        app.settings.update { it.copy(topColumns = columns, topRows = rows) }
        val top = live().filter { it.area == Area.TOP }
        if (top.all { fits(it, top, columns * APP_CELLS, rows * APP_CELLS) }) return true
        app.settings.update { it.copy(topColumns = old.topColumns, topRows = old.topRows) }
        return false
    }

    /** Üst paneldeki uygulamaları boşluksuz, baştan dizer. */
    fun tidyTop(): Boolean = save(tidy(live(), columnsOf(Area.TOP), rowsOf(Area.TOP)!!, Area.TOP, APP_CELLS)?.filter { it.area == Area.TOP })

    fun newAppId() = minOf(0, app.widgetItems.value.minOfOrNull { it.id } ?: 0) - 1

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun rowsOf(area: Area) = when (area) {
        Area.HOME -> homeRows
        Area.TOP -> app.settings.value.topRows * APP_CELLS
        Area.PAGE -> null
    }
    fun columnsOf(area: Area) = when (area) {
        Area.HOME -> HOME_COLUMNS
        Area.TOP -> app.settings.value.topColumns * APP_CELLS
        Area.PAGE -> PAGE_COLUMNS
    }

    /** Widget'ın istediği boy, hücre olarak. */
    fun sized(id: Int, info: AppWidgetProviderInfo, area: Area): WidgetItem {
        val density = app.resources.displayMetrics.density
        val (width, height) = when (area) {
            Area.HOME -> homeCell to homeCell
            Area.TOP -> topCellWidth to topCellHeight
            Area.PAGE -> pageCell to pageCell
        }
        // Hücrenin kendi kenar boşluğu widget'ın istediği yerden yemesin.
        val gap = 2 * WIDGET_GAP * density
        fun cells(min: Int, cell: Float) = ceil((min + gap) / (cell * density)).toInt().coerceAtLeast(2 * MIN_CELLS)
        return WidgetItem(id, area, 0, 0, cells(info.minWidth, width), cells(info.minHeight, height))
    }

    fun label(id: Int): String = info(id)?.loadLabel(app.packageManager) ?: "Kullanılamıyor"

    /** En çok [width] x [height] dp yere sığar mı? */
    private fun fits(info: AppWidgetProviderInfo, width: Int, height: Int): Boolean {
        val density = app.resources.displayMetrics.density
        // Küçültülemeyen yönde en küçük boy bildirilse de geçerli değildir.
        fun least(min: Int, resized: Int, flag: Int) = if (resized > 0 && info.resizeMode and flag != 0) minOf(min, resized) else min
        return least(info.minWidth, info.minResizeWidth, AppWidgetProviderInfo.RESIZE_HORIZONTAL) <= width * density &&
            least(info.minHeight, info.minResizeHeight, AppWidgetProviderInfo.RESIZE_VERTICAL) <= height * density
    }

    fun fitsSide(info: AppWidgetProviderInfo) = fits(info, 80, LIVE_HEIGHT)
    fun fitsDock(info: AppWidgetProviderInfo) = fits(info, app.settings.value.dockIcon + 8, app.settings.value.dockIcon + 8)

    /** Alandaki ilk boş yere koyar. Yer yoksa false. */
    fun place(id: Int, info: AppWidgetProviderInfo, area: Area): Boolean {
        val spot = firstFree(sized(id, info, area), live(), columnsOf(area), rowsOf(area)) ?: return false
        app.widgetItems.update { it + spot }
        return true
    }

    /** Büyüyen widget komşularını aşağı iter; yer kalmayınca sığdığı kadar büyür. */
    fun resize(from: WidgetItem, to: WidgetItem): Boolean = save(resized(from, to, live(), columnsOf(to.area), rowsOf(to.area)))

    /** Taşırken boyut korunur: kenara dayanan widget küçülmez, içeride durur. */
    private fun inside(item: WidgetItem): WidgetItem {
        val y = item.y.coerceIn(0, rowsOf(item.area)?.let { (it - item.h).coerceAtLeast(0) } ?: Int.MAX_VALUE)
        return item.copy(x = item.x.coerceIn(0, (columnsOf(item.area) - item.w).coerceAtLeast(0)), y = y)
    }

    /** Konduğu yerdekiler aşağı kayar; buna yer yoksa en yakın boş yere gider. */
    fun move(item: WidgetItem): Boolean = save(plan(item))

    /** İlk öğe taşınanın konacağı yerdir. */
    fun plan(item: WidgetItem): List<WidgetItem>? {
        val spot = inside(item)
        val cols = columnsOf(item.area)
        val rows = rowsOf(item.area)
        val all = live()
        return makeRoom(spot, all, cols, rows) ?: rows?.let { nearestFree(spot, all, cols, it) }?.let(::listOf)
    }

    private fun save(changed: List<WidgetItem>?): Boolean {
        if (changed == null) return false
        val byId = changed.associateBy { it.id }
        app.widgetItems.update { all -> all.map { byId[it.id] ?: it } }
        return true
    }

    /** Başka bir alana taşır; yer yoksa false. */
    fun moveTo(item: WidgetItem, area: Area): Boolean {
        val spot = firstFree(item.copy(area = area), live(), columnsOf(area), rowsOf(area)) ?: return false
        app.widgetItems.update { all -> all.map { if (it.id == item.id) spot else it } }
        return true
    }

    /** Uygulamayı alandaki ilk boş yere koyar; zaten oradaysa dokunmaz. Yer yoksa false. */
    fun placeApp(key: String, area: Area): Boolean {
        val all = live()
        if (all.any { it.app == key && it.area == area }) return true
        val spot = firstFree(WidgetItem(newAppId(), area, 0, 0, APP_CELLS, APP_CELLS, key), all, columnsOf(area), rowsOf(area)) ?: return false
        app.widgetItems.update { it + spot }
        return true
    }

    fun removeApp(key: String, area: Area) = app.widgetItems.update { all -> all.filter { it.app != key || it.area != area } }

    /** Panelde ya da sütunda simge gibi duran widget'ı serbest alana taşır. */
    fun release(id: Int, area: Area): Boolean {
        val info = info(id) ?: return false
        val spot = firstFree(sized(id, info, area), live(), columnsOf(area), rowsOf(area)) ?: return false
        app.widgetItems.update { it + spot }
        app.settings.update { it.without(widgetKey(id)) }
        return true
    }

    /** Serbest alandaki küçük widget'ı yan panele, uygulamaların arasına koyar. */
    fun toSide(id: Int) {
        app.widgetItems.update { all -> all.filter { it.id != id } }
        app.settings.update { it.copy(side = it.side.orEmpty() + widgetKey(id)) }
    }

    fun remove(id: Int) {
        host.deleteAppWidgetId(id)
        app.widgetItems.update { all -> all.filter { it.id != id } }
        app.settings.update { it.without(widgetKey(id)) }
    }

    /** Kurulumu yarıda kalmış kimlikler sağlayıcıyı boşuna çalıştırmasın. */
    fun dropOrphans() {
        val known = app.widgetItems.value.mapTo(HashSet()) { it.id }
        app.settings.value.run { dock.orEmpty() + side.orEmpty() }.mapNotNullTo(known, ::widgetIdOf)
        runCatching { host.appWidgetIds.filter { it !in known }.forEach(host::deleteAppWidgetId) }
    }
}

/** Widget'ların arasındaki boşluğun yarısı, dp. */
const val WIDGET_GAP = 4

/** Widget'ın kendi dokunuşlarını bozmadan uzun basmayı yakalar. */
class WidgetView(context: Context) : AppWidgetHostView(context) {
    var onHold: (() -> Unit)? = null
    /** Basılı tuttuktan sonra parmağın aldığı yol. Görünüm de oynadığı için ekran koordinatıyla ölçülür. */
    var onDrag: ((Float, Float) -> Unit)? = null
    var onDrop: ((moved: Boolean) -> Unit)? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var held = false
    private var x = 0f
    private var y = 0f
    private var rawX = 0f
    private var rawY = 0f
    private var moved = false
    private val hold = Runnable {
        val action = onHold ?: return@Runnable
        held = true
        parent?.requestDisallowInterceptTouchEvent(true) // Panel hareketi ve kaydırma araya girmesin
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        action()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                moved = false
                rawX = e.rawX
                rawY = e.rawY
                x = e.x
                y = e.y
                removeCallbacks(hold)
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (held) {
                val dx = e.rawX - rawX
                val dy = e.rawY - rawY
                if (abs(dx) > slop || abs(dy) > slop) moved = true
                if (moved) onDrag?.invoke(dx, dy)
            } else if (abs(e.x - x) > slop || abs(e.y - y) > slop) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                if (held) onDrop?.invoke(moved && e.actionMasked == MotionEvent.ACTION_UP)
            }
        }
        return super.dispatchTouchEvent(e)
    }

    // Uzun basma tuttuysa parmak kalkınca widget'ın düğmesi çalışmasın.
    override fun onInterceptTouchEvent(e: MotionEvent) = held || super.onInterceptTouchEvent(e)
    override fun onTouchEvent(e: MotionEvent) = super.onTouchEvent(e) || true

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        removeCallbacks(report)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Parmak çekerken her karede sağlayıcıyı uyandırma, durunca bir kez bildir.
        removeCallbacks(report)
        if (w > 0 && h > 0) postDelayed(report, 120)
    }

    private val report = Runnable {
        val info = appWidgetInfo ?: return@Runnable
        // Sistem bildirilen boydan kendi boşluğunu düşer; o boşluğu kaldırdığımız için geri ekle.
        val p = getDefaultPaddingForWidget(context, info.provider, null)
        val d = resources.displayMetrics.density
        updateAppWidgetSize(Bundle(), listOf(SizeF((width + p.left + p.right) / d, (height + p.top + p.bottom) / d)))
    }

    /** Android her widget'ın içine boşluk ekler; dar widget'larda yazıyı kesiyordu. Aralığı ızgara veriyor. */
    override fun setAppWidget(id: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(id, info)
        setPadding(0, 0, 0, 0)
    }
}

/** Widget sayfası yalnız içinde önceden konmuş widget varsa vardır. */
fun App.hasWidgetPage() = widgetItems.value.any { it.area == Area.PAGE }

fun App.usable(action: Action) = if (action == Action.WIDGETS && !hasWidgetPage()) Action.NONE else action
