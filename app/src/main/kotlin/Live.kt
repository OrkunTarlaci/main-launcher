package io.github.orkuntarlaci.sade

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Uygulamaların arasında duran küçük widget. Dokunuşu widget'ın kendisi karşılar, basılı tutunca menü açılır, sürükleyince taşınır. */
@Composable
fun LiveCell(state: HomeState, item: Item.Live, modifier: Modifier, from: Place) {
    val app = LocalContext.current.app
    val locked = LocalSettings.current.lockWidgets
    val revision by app.widgets.revision.collectAsStateWithLifecycle()
    val info = remember(item.id, revision) { app.widgets.info(item.id) }
    if (info == null) return Tappable(state, item, modifier, from) { WidgetPreview(item.id, LocalSettings.current.dockIcon.dp) }
    key(item.id) {
        Box(modifier) {
            AndroidView(
                factory = { app.widgets.host.createView(it, item.id, info) },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it as WidgetView
                    it.onHold = { state.popup = Popup.LiveMenu(item) }
                    it.onDrag = { _, _ -> if (!locked && state.drag == null) state.startDrag(item, from) }
                },
            )
        }
    }
}

/** Widget'ın seçicideki küçük resmi; yoksa sade bir simge. */
@Composable
fun WidgetPreview(id: Int, size: Dp) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, id) { value = context.app.widgets.info(id)?.let { context.previewOf(it) } }
    Box(Modifier.size(size), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Box(Modifier.fillMaxSize().background(Ink.field, CircleShape), Alignment.Center) { Glyph(Rounded.Widgets, null, size = size * 0.5f) }
    }
}

suspend fun Context.previewOf(info: android.appwidget.AppWidgetProviderInfo): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val d = info.loadPreviewImage(this@previewOf, 0) ?: info.loadIcon(this@previewOf, 0) ?: return@runCatching null
        val scale = minOf(1f, 512f / maxOf(d.intrinsicWidth, d.intrinsicHeight, 1))
        d.toBitmap((d.intrinsicWidth * scale).toInt().coerceAtLeast(1), (d.intrinsicHeight * scale).toInt().coerceAtLeast(1)).asImageBitmap()
    }.getOrNull()
}
