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

const val HOME_COLUMNS = 8
const val PAGE_COLUMNS = 8

/** Widget kimliklerini, yerlerini ve güncelleme dinleyicisini yönetir. */
class Widgets(private val app: App) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(app)
    private val changes = MutableStateFlow(0)
    /** Sağlayıcı güncellenince ya da kaldırılınca artar. */
    val revision = changes.asStateFlow()

    /** Ekran ölçülünce yazılır; yeni widget'ın boyunu hücreye çevirmek için gerekir. */
    var homeRows = 12
    var homeCell = 35f
    var pageCell = 43f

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
        val apps = app.apps.all.value
        val folders = app.settings.value.folders
        val present = app.widgetItems.value.filter { i ->
            i.app == null || apps.any { it.key == i.app } || folders.any { FOLDER_PREFIX + it.id == i.app }
        }
        return settle(present, HOME_COLUMNS, homeRows)
    }

    fun newAppId() = minOf(0, app.widgetItems.value.minOfOrNull { it.id } ?: 0) - 1

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun rowsOf(area: Area) = if (area == Area.HOME) homeRows else null
    fun columnsOf(area: Area) = if (area == Area.HOME) HOME_COLUMNS else PAGE_COLUMNS

    /** Ana ekranda yer kalmadıysa sayfaya koyar. Nereye konduğunu döndürür. */
    fun place(id: Int, info: AppWidgetProviderInfo, area: Area): Area {
        val density = app.resources.displayMetrics.density
        fun sized(a: Area): WidgetItem {
            val cell = (if (a == Area.HOME) homeCell else pageCell) * density
            return WidgetItem(id, a, 0, 0, ceil(info.minWidth / cell).toInt().coerceAtLeast(2), ceil(info.minHeight / cell).toInt().coerceAtLeast(2))
        }
        var placed = area
        app.widgetItems.update { stored ->
            val all = live()
            val spot = (if (area == Area.HOME) firstFree(sized(Area.HOME), all, HOME_COLUMNS, homeRows) else null)
                ?: firstFree(sized(Area.PAGE), all, PAGE_COLUMNS, null)!!
            placed = spot.area
            stored + spot
        }
        return placed
    }

    fun resize(item: WidgetItem) = change(clamp(item, columnsOf(item.area), rowsOf(item.area)))

    /** Taşırken boyut korunur: kenara dayanan widget küçülmez, içeride durur. */
    fun move(item: WidgetItem): Boolean {
        val cols = columnsOf(item.area)
        val rows = rowsOf(item.area)
        val y = item.y.coerceAtLeast(0).let { if (rows == null) it else it.coerceAtMost((rows - item.h).coerceAtLeast(0)) }
        return change(item.copy(x = item.x.coerceIn(0, (cols - item.w).coerceAtLeast(0)), y = y))
    }

    private fun change(item: WidgetItem): Boolean {
        val ok = fits(item, live(), columnsOf(item.area), rowsOf(item.area))
        if (ok) app.widgetItems.update { all -> all.map { if (it.id == item.id) item else it } }
        return ok
    }

    /** Diğer alana taşır; yer yoksa false. */
    fun moveToOther(item: WidgetItem): Boolean {
        val area = if (item.area == Area.HOME) Area.PAGE else Area.HOME
        val spot = firstFree(item.copy(area = area), live(), columnsOf(area), rowsOf(area)) ?: return false
        app.widgetItems.update { all -> all.map { if (it.id == item.id) spot else it } }
        return true
    }

    fun remove(id: Int) {
        host.deleteAppWidgetId(id)
        app.widgetItems.update { all -> all.filter { it.id != id } }
    }

    /** Kurulumu yarıda kalmış kimlikler sağlayıcıyı boşuna çalıştırmasın. */
    fun dropOrphans() {
        val known = app.widgetItems.value.mapTo(HashSet()) { it.id }
        runCatching { host.appWidgetIds.filter { it !in known }.forEach(host::deleteAppWidgetId) }
    }
}

/** Widget'ın kendi dokunuşlarını bozmadan uzun basmayı yakalar. */
class WidgetView(context: Context) : AppWidgetHostView(context) {
    var onHold: (() -> Unit)? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var held = false
    private var x = 0f
    private var y = 0f
    private val hold = Runnable {
        val action = onHold ?: return@Runnable
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        action()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                x = e.x
                y = e.y
                removeCallbacks(hold)
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - x) > slop || abs(e.y - y) > slop) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return super.dispatchTouchEvent(e)
    }

    // Uzun basma tuttuysa parmak kalkınca widget'ın düğmesi çalışmasın.
    override fun onInterceptTouchEvent(e: MotionEvent) = held || super.onInterceptTouchEvent(e)
    override fun onTouchEvent(e: MotionEvent) = super.onTouchEvent(e) || true

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val d = resources.displayMetrics.density
        if (w > 0 && h > 0 && appWidgetInfo != null) post { updateAppWidgetSize(Bundle(), listOf(SizeF(w / d, h / d))) }
    }
}
