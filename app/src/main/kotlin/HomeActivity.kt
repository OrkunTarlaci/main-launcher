package io.github.orkuntarlaci.sade

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.UserHandle
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity() {
    // Animasyonlar kare saatine ihtiyaç duyar.
    private val state by lazy {
        HomeState(CoroutineScope(lifecycleScope.coroutineContext + AndroidUiDispatcher.Main)) { app.settings.value.speed }
    }

    // Kurulum sırasında başka uygulamanın ekranı açılır; süreç ölürse kaldığı yerden devam eder.
    private var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingArea = Area.HOME

    private val pick = registerForActivityResult(StartActivityForResult()) { result ->
        val data = result.data
        val provider = data?.let { IntentCompat.getParcelableExtra(it, EXTRA_PROVIDER, ComponentName::class.java) }
        val user = data?.let { IntentCompat.getParcelableExtra(it, EXTRA_USER, UserHandle::class.java) }
        if (result.resultCode == RESULT_OK && provider != null && user != null) bind(provider, user)
    }
    private val allow = registerForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) configure() else abandon()
    }
    private val speech = registerForActivityResult(StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
            state.query = it
            state.open(Panel.SEARCH)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        savedInstanceState?.let {
            pendingId = it.getInt("id", pendingId)
            pendingArea = Area.entries[it.getInt("area")]
        }
        if (savedInstanceState == null) {
            app.widgets.dropOrphans()
            addFromSettings(intent)
        }
        setContent {
            SadeTheme { HomeScreen(state, ::perform, ::addWidget, ::listen) }
        }
        lifecycleScope.launch {
            app.settings.flow.map { it.wallpaper }.distinctUntilChanged().collect { on ->
                window.setBackgroundDrawable(ColorDrawable(if (on) Color.TRANSPARENT else Color.BLACK))
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { app.updater.checkIfDue() }
        }
    }

    override fun onStart() {
        super.onStart()
        app.widgets.start()
        if (app.apps.pinned.value.isEmpty()) app.apps.refresh()
    }

    override fun onStop() {
        app.widgets.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) state.closeAll()
        addFromSettings(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("id", pendingId)
        outState.putInt("area", pendingArea.ordinal)
    }

    private fun perform(action: Action) {
        when (action) {
            Action.NONE -> Unit
            Action.LIST -> state.open(Panel.LIST)
            Action.FAVORITES -> state.open(Panel.FAVORITES)
            Action.SIDE -> state.open(Panel.SIDE)
            Action.WIDGETS -> state.open(Panel.WIDGETS)
            Action.SEARCH -> state.open(Panel.SEARCH)
            Action.NOTIFICATIONS -> openNotifications()
            Action.SETTINGS -> open(Intent(this, SettingsActivity::class.java))
        }
    }

    /** Bunun resmî bir yolu yok; çalışmazsa sessizce kalmak yerine söyler. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openNotifications() {
        runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")) }
            .onFailure { fail("Bu telefonda bildirimler launcher'dan açılamıyor", it) }
    }

    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
        runCatching { speech.launch(intent) }.onFailure { fail("Telefonda sesle arama uygulaması yok", it) }
    }

    private fun addFromSettings(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_ADD_WIDGET, false)) return
        intent.removeExtra(EXTRA_ADD_WIDGET)
        state.closeAll()
        addWidget(Area.HOME)
    }

    private fun addWidget(area: Area) {
        pendingArea = area
        pick.launch(Intent(this, WidgetPickerActivity::class.java))
    }

    private fun bind(provider: ComponentName, user: UserHandle) {
        abandon() // Yarım kalmış önceki kurulum varsa bırak
        pendingId = app.widgets.host.allocateAppWidgetId()
        if (app.widgets.manager.bindAppWidgetIdIfAllowed(pendingId, user, provider, null)) return configure()
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, user)
        runCatching { allow.launch(ask) }.onFailure {
            fail("Widget izni istenemedi", it)
            abandon()
        }
    }

    private fun configure() {
        val info = app.widgets.info(pendingId) ?: return abandon()
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        if (info.configure == null || info.widgetFeatures and optional == optional) return finishAdding()
        runCatching { app.widgets.host.startAppWidgetConfigureActivityForResult(this, pendingId, 0, CONFIGURE, null) }.onFailure {
            fail("Widget kurulum ekranı açılamadı", it)
            abandon()
        }
    }

    // Kurulum ekranını sistem adına host başlatır; yeni sonuç API'si bu yolu desteklemiyor.
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIGURE) if (resultCode == Activity.RESULT_OK) finishAdding() else abandon()
    }

    private fun finishAdding() {
        val info = app.widgets.info(pendingId) ?: return abandon()
        val placed = app.widgets.place(pendingId, info, pendingArea)
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
        if (placed != pendingArea) fail("Ana ekranda yer yok, widget sayfasına eklendi")
        if (placed == Area.PAGE) state.open(Panel.WIDGETS)
    }

    private fun abandon() {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) app.widgets.host.deleteAppWidgetId(pendingId)
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    companion object {
        const val EXTRA_PROVIDER = "provider"
        const val EXTRA_USER = "user"
        const val EXTRA_ADD_WIDGET = "add_widget"
        const val CONFIGURE = 41
        const val RECONFIGURE = 42
    }
}
