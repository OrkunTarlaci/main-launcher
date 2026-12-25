package io.github.orkuntarlaci.sade

import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** İkonları ekranda görünecekleri boyutta bir kez çizer; en çok 16 MB tutar. */
class Icons(private val app: App) {
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val density = app.resources.displayMetrics
    private val decoding = Dispatchers.IO.limitedParallelism(4)
    private val cache = object : LruCache<String, ImageBitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    private fun id(entry: AppEntry, shape: IconShape) = "${entry.key}|$shape|${pixels()}"

    /** Tek boyut saklanır: sütun ve liste aynı bitmap'i kullanır. */
    private fun pixels() = (maxOf(app.settings.value.iconSize, app.settings.value.dockIcon) * density.density).toInt()

    fun peek(entry: AppEntry, shape: IconShape): ImageBitmap? = cache.get(id(entry, shape))

    suspend fun load(entry: AppEntry, shape: IconShape): ImageBitmap? = withContext(decoding) {
        peek(entry, shape) ?: runCatching {
            val drawable = launcherApps.resolveActivity(Intent().setComponent(entry.component), entry.user)
                ?.getIcon(density.densityDpi)
                ?: app.packageManager.defaultActivityIcon
            draw(drawable, pixels(), shape).asImageBitmap().also { cache.put(id(entry, shape), it) }
        }.getOrNull()
    }

    fun forget(packageName: String) =
        cache.snapshot().keys.filter { it.startsWith("$packageName/") }.forEach { cache.remove(it) }

    fun clear() = cache.evictAll()
    fun trim() = cache.trimToSize(4 * 1024)

    private fun draw(d: Drawable, size: Int, shape: IconShape): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = size.toFloat()
        val radius = if (shape == IconShape.ROUND) s / 2 else s * 0.28f
        val outline = Path().apply { addRoundRect(0f, 0f, s, s, radius, radius, Path.Direction.CW) }
        if (shape == IconShape.SYSTEM) {
            d.setBounds(0, 0, size, size)
            d.draw(canvas)
        } else if (d is AdaptiveIconDrawable) {
            canvas.clipPath(outline)
            // Uyarlanır ikon katmanları görünür alandan her yanda dörtte bir taşar.
            val extra = size / 4
            for (layer in listOfNotNull(d.background, d.foreground)) {
                layer.setBounds(-extra, -extra, size + extra, size + extra)
                layer.draw(canvas)
            }
        } else {
            d.setBounds(0, 0, size, size)
            d.draw(canvas)
            // Eski tip köşeli ikonların köşesi doluysa yuvarla; kendi biçimi olanlara dokunma.
            if (Color.alpha(bitmap.getPixel(size / 50, size / 50)) > 200) {
                val square = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                bitmap.eraseColor(Color.TRANSPARENT)
                canvas.clipPath(outline)
                canvas.drawBitmap(square, 0f, 0f, null)
            }
        }
        return bitmap
    }
}

fun ComponentName.key(serial: Long) = "${flattenToShortString()}#$serial"
