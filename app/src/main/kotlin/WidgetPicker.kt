package io.github.orkuntarlaci.sade

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.UserManager
import android.view.MotionEvent
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Choice(val info: AppWidgetProviderInfo, val name: String)
private class Source(val packageName: String, val label: String, val widgets: List<Choice>)

/** Telefondaki bütün widget'lar, uygulamalarına göre gruplanmış ve aranabilir. */
class WidgetPickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            SadeTheme {
                Picker { info ->
                    setResult(RESULT_OK, Intent().putExtra(HomeActivity.EXTRA_PROVIDER, info.provider).putExtra(HomeActivity.EXTRA_USER, info.profile))
                    finish()
                }
            }
        }
    }
}

@Composable
private fun Picker(onPick: (AppWidgetProviderInfo) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val apps by app.apps.all.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val sources by produceState<List<Source>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            context.getSystemService(UserManager::class.java).userProfiles
                .flatMap { app.widgets.manager.getInstalledProvidersForProfile(it) }
                .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
                .filter { it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
                .groupBy { it.provider.packageName }
                .map { (pkg, list) ->
                    val label = runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)
                    Source(pkg, label, list.map { Choice(it, it.loadLabel(pm)) })
                }
                .sortedWith { a, b -> turkishCollator().compare(a.label, b.label) }
        }
    }
    val shown = remember(sources, query) {
        val all = sources.orEmpty()
        if (query.isBlank()) all else all.mapNotNull { s ->
            if (matchRank(s.label, query) != null) return@mapNotNull s
            val matching = s.widgets.filter { matchRank(it.name, query) != null }
            if (matching.isEmpty()) null else Source(s.packageName, s.label, matching)
        }
    }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).systemBarsPadding().imePadding()) {
        Label("Widget ekle", Modifier.padding(start = 20.dp, top = 20.dp, bottom = 12.dp), size = 22, weight = FontWeight.Medium)
        Field(query, "Widget ara", Modifier.padding(horizontal = 16.dp)) { query = it }
        if (sources != null && shown.isEmpty()) Label("Eşleşen widget yok.", Modifier.padding(24.dp), color = Ink.soft)
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(shown, { it.packageName }) { source ->
                val expanded = open == source.packageName || query.isNotBlank() && shown.size <= 3
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable { open = if (open == source.packageName) null else source.packageName }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        apps.find { it.packageName == source.packageName }?.let { AppIcon(it, 40.dp) }
                            ?: PackageIcon(source.packageName)
                        Label(source.label, Modifier.weight(1f).padding(start = 14.dp), size = 16, lines = 1)
                        Label("${source.widgets.size}", Modifier.padding(end = 8.dp), color = Ink.soft)
                        Glyph(if (expanded) Rounded.ExpandLess else Rounded.ExpandMore, if (expanded) "Kapat" else "Aç", tint = Ink.soft)
                    }
                    if (expanded) source.widgets.forEach { choice -> ChoiceRow(choice) { onPick(choice.info) } }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(choice: Choice, onClick: () -> Unit) {
    // Etiket alışıldık ölçüde: 3 ince hücre bir birim.
    val cell = 3 * LocalContext.current.app.widgets.pageCell * LocalContext.current.resources.displayMetrics.density
    val info = choice.info
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).background(Ink.sheet, RoundedCornerShape(16.dp)).padding(12.dp), Alignment.Center) { Preview(info) }
        Row(Modifier.padding(top = 8.dp)) {
            Label(choice.name, Modifier.weight(1f), lines = 1)
            Label("${ceil(info.minWidth / cell).toInt().coerceIn(2, PAGE_COLUMNS / 3)} × ${ceil(info.minHeight / cell).toInt().coerceAtLeast(2)}", color = Ink.soft)
        }
    }
}

/** Ana ekranda ikonu olmayan ama widget sunan uygulamalar için. */
@Composable
private fun PackageIcon(name: String) {
    val pm = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { runCatching { pm.getApplicationIcon(name).toBitmap(120, 120).asImageBitmap() }.getOrNull() }
    }
    Box(Modifier.size(40.dp)) { icon?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

@Composable
private fun Preview(info: AppWidgetProviderInfo) {
    val context = LocalContext.current
    if (info.previewLayout != 0) {
        // Android 12+: uygulamanın kendi örnek düzeni.
        AndroidView(
            factory = {
                object : AppWidgetHostView(it) {
                    override fun dispatchTouchEvent(e: MotionEvent) = false
                }.apply {
                    setAppWidget(-1, info)
                    updateAppWidget(RemoteViews(info.provider.packageName, info.previewLayout))
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val image by produceState<ImageBitmap?>(null, info) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val d = info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0) ?: return@runCatching null
                val w = d.intrinsicWidth.coerceAtLeast(1)
                val h = d.intrinsicHeight.coerceAtLeast(1)
                val scale = minOf(1f, 900f / w, 450f / h)
                d.toBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).asImageBitmap()
            }.getOrNull()
        }
    }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Inside) }
}
