package io.github.orkuntarlaci.sade

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bir uygulama "ana ekrana ekle" dediğinde açılır ve nereye konacağını sorar.
 * Varsayılan launcher bu ekranı sunmazsa Android isteği uygulamaya "desteklenmiyor" diye geri çevirir.
 */
class PinActivity : ComponentActivity() {
    private enum class Target(val done: String) {
        SIDE("Yan panele eklendi"), TOP("Üst panele eklendi"), DOCK("Kenar sütununa eklendi"), HOME("Ana ekrana eklendi"), PAGE("Widget sayfasına eklendi")
    }

    private lateinit var request: LauncherApps.PinItemRequest
    private var target = Target.SIDE
    private var id = AppWidgetManager.INVALID_APPWIDGET_ID

    private val allow = registerForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) configure() else abandon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        savedInstanceState?.let {
            target = Target.entries[it.getInt("target")]
            id = it.getInt("id")
        }
        // Sistemden gelmeyen çağrıda istek boştur.
        request = getSystemService(LauncherApps::class.java).getPinItemRequest(intent)?.takeIf { it.isValid } ?: return finish()
        val shortcut = request.shortcutInfo
        val widget = request.getAppWidgetProviderInfo(this)
        if (shortcut == null && widget == null) return finish()
        setContent {
            SadeTheme {
                val name = widget?.loadLabel(packageManager) ?: (shortcut!!.shortLabel ?: shortcut.id).toString()
                val image by produceState<ImageBitmap?>(null) {
                    value = if (widget != null) previewOf(widget) else withContext(Dispatchers.IO) {
                        runCatching {
                            getSystemService(LauncherApps::class.java).getShortcutIconDrawable(shortcut!!, 0)?.toBitmap(192, 192)?.asImageBitmap()
                        }.getOrNull()
                    }
                }
                Sheet(name, image) {
                    if (widget == null || app.widgets.fitsSide(widget)) MenuRow(Rounded.ViewSidebar, "Yan panel") { choose(Target.SIDE) }
                    MenuRow(Rounded.KeyboardArrowDown, "Üst panel") { choose(Target.TOP) }
                    if (widget == null || app.widgets.fitsDock(widget)) MenuRow(Rounded.MoreVert, "Kenar sütunu") { choose(Target.DOCK) }
                    MenuRow(Rounded.Home, "Ana ekran") { choose(Target.HOME) }
                    if (widget != null) MenuRow(Rounded.Widgets, "Widget sayfası") { choose(Target.PAGE) }
                    MenuRow(Rounded.Close, "Vazgeç", Ink.soft) { finish() }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("target", target.ordinal)
        outState.putInt("id", id)
    }

    @Composable
    private fun Sheet(name: String, image: ImageBitmap?, rows: @Composable () -> Unit) = Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures { finish() } }.navigationBarsPadding().padding(12.dp),
        Alignment.BottomCenter,
    ) {
        Column(Modifier.fillMaxWidth().background(Ink.sheet, RoundedCornerShape(24.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(8.dp)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp), Alignment.Center) { image?.let { Image(it, null, Modifier.fillMaxSize()) } }
                Column(Modifier.padding(start = 14.dp)) {
                    Label(name, size = 18, weight = FontWeight.Medium, lines = 1)
                    Label("Nereye eklensin?", size = 14, color = Ink.soft)
                }
            }
            rows()
        }
    }

    private fun choose(to: Target) {
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) return // İlk dokunuş sürüyor
        target = to
        val info = request.getAppWidgetProviderInfo(this) ?: return addShortcut()
        id = app.widgets.host.allocateAppWidgetId()
        if (app.widgets.manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) return configure()
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        runCatching { allow.launch(ask) }.onFailure {
            fail("Widget izni istenemedi", it)
            abandon()
        }
    }

    private fun addShortcut() {
        val entry = app.apps.entry(request.shortcutInfo!!)
        if (!accept(null)) return
        val placed = when (target) {
            Target.HOME -> app.widgets.placeApp(entry.key, Area.HOME)
            Target.TOP -> app.widgets.placeApp(entry.key, Area.TOP)
            else -> false
        }
        // Yer kalmadıysa simge kaybolmasın, yan panele konsun.
        val done = if (target == Target.DOCK || placed) target else Target.SIDE
        if (done == Target.DOCK) app.settings.update { it.copy(dock = it.dock.orEmpty() - entry.key + entry.key) }
        if (done == Target.SIDE) app.settings.update { it.copy(side = it.side.orEmpty() - entry.key + entry.key) }
        app.apps.refresh()
        tell(if (done == target) done.done else "Burada yer yok, yan panele eklendi")
        finish()
    }

    private fun configure() {
        val info = app.widgets.info(id) ?: return abandon()
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        if (info.configure == null || info.widgetFeatures and optional == optional) return addWidget()
        runCatching { app.widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, HomeActivity.CONFIGURE, null) }.onFailure {
            fail("Widget kurulum ekranı açılamadı", it)
            abandon()
        }
    }

    // Kurulum ekranını sistem adına host başlatır; yeni sonuç API'si bu yolu desteklemiyor.
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == HomeActivity.CONFIGURE) if (resultCode == Activity.RESULT_OK) addWidget() else abandon()
    }

    private fun addWidget() {
        val info = app.widgets.info(id) ?: return abandon()
        if (!accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) })) return abandon()
        val key = widgetKey(id)
        val done = when (target) {
            Target.SIDE -> target.also { app.settings.update { it.copy(side = it.side.orEmpty() + key) } }
            Target.DOCK -> target.also { app.settings.update { it.copy(dock = it.dock.orEmpty() + key) } }
            else -> when (app.widgets.place(id, info, when (target) { Target.HOME -> Area.HOME; Target.TOP -> Area.TOP; else -> Area.PAGE })) {
                Area.HOME -> Target.HOME
                Area.TOP -> Target.TOP
                Area.PAGE -> Target.PAGE
            }
        }
        tell(if (done == target) done.done else "Burada yer yok, widget sayfasına eklendi")
        finish()
    }

    private fun accept(options: Bundle?): Boolean = runCatching { request.isValid && request.accept(options) }.getOrDefault(false)
        .also { if (!it) fail("Eklenemedi, uygulamadan yeniden dene") }

    private fun abandon() {
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) app.widgets.host.deleteAppWidgetId(id)
        finish()
    }
}
