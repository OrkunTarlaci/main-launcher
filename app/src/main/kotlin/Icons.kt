package io.github.orkuntarlaci.sade

import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
            val drawable = (if (entry.shortcut != null) app.apps.shortcutInfo(entry)?.let { launcherApps.getShortcutIconDrawable(it, density.densityDpi) }
            else launcherApps.resolveActivity(Intent().setComponent(entry.component), entry.user)
                ?.getIcon(density.densityDpi))
                ?: app.packageManager.defaultActivityIcon
            draw(drawable, pixels(), shape).asImageBitmap().also { cache.put(id(entry, shape), it) }
        }.getOrNull()
    }

    fun forget(packageName: String) =
        cache.snapshot().keys.filter { it.removePrefix(SHORTCUT_PREFIX).startsWith("$packageName/") }.forEach { cache.remove(it) }

    fun clear() = cache.evictAll()
    fun trim() = cache.trimToSize(4 * 1024)

    private fun draw(d: Drawable, size: Int, shape: IconShape): Bitmap {
        val flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flat)
        if (shape != IconShape.SYSTEM && d is AdaptiveIconDrawable) {
            // Uyarlanır ikon katmanları görünür alandan her yanda dörtte bir taşar.
            val extra = size / 4
            for (layer in listOfNotNull(d.background, d.foreground)) {
                layer.setBounds(-extra, -extra, size + extra, size + extra)
                layer.draw(canvas)
            }
            return cut(flat, shape)
        }
        d.setBounds(0, 0, size, size)
        d.draw(canvas)
        return if (shape == IconShape.SYSTEM) flat else cut(fill(flat), shape)
    }

    /** Eski tip ikonu kareye yayar. Kendi biçimi olanları (yıldız, harf gibi) beyaz zemine oturtur. */
    private fun fill(icon: Bitmap): Bitmap {
        val n = icon.width
        val pixels = IntArray(n * n).also { icon.getPixels(it, 0, n, 0, 0, n, n) }
        fun solid(x: Int, y: Int) = Color.alpha(pixels[y * n + x]) > 200
        val box = Rect(n, n, -1, -1)
        for (y in 0 until n) for (x in 0 until n) if (solid(x, y)) {
            box.set(minOf(box.left, x), minOf(box.top, y), maxOf(box.right, x), maxOf(box.bottom, y))
        }
        if (box.right < box.left) return icon
        box.right++
        box.bottom++
        val side = maxOf(box.width(), box.height())
        // İçine çizilen daire doluysa ikonun kendi zemini vardır; doğrudan kesilebilir.
        var inside = 0
        var filled = 0
        for (y in box.top until box.bottom) for (x in box.left until box.right) {
            val dx = x + 0.5f - box.exactCenterX()
            val dy = y + 0.5f - box.exactCenterY()
            if (dx * dx + dy * dy < side * side * 0.23f) {
                inside++
                if (solid(x, y)) filled++
            }
        }
        val hasPlate = minOf(box.width(), box.height()) > side * 0.92f && filled > inside * 0.95f
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = n * (if (hasPlate) 1f else 0.62f) / side
        if (!hasPlate) canvas.drawColor(Color.WHITE)
        val w = box.width() * scale / 2
        val h = box.height() * scale / 2
        canvas.drawBitmap(icon, box, RectF(n / 2f - w, n / 2f - h, n / 2f + w, n / 2f + h), Paint(Paint.FILTER_BITMAP_FLAG))
        icon.recycle()
        return out
    }

    /** clipPath kenarı tırtıklı bırakır; gölgelendiriciyle çizince kenar yumuşak olur. */
    private fun cut(square: Bitmap, shape: IconShape): Bitmap {
        val s = square.width.toFloat()
        val radius = if (shape == IconShape.ROUND) s / 2 else s * 0.28f
        val out = Bitmap.createBitmap(square.width, square.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(out).drawRoundRect(0f, 0f, s, s, radius, radius, paint)
        square.recycle() // Çöp toplayıcıyı beklemeden belleği geri ver
        return out
    }
}

fun ComponentName.key(serial: Long) = "${flattenToShortString()}#$serial"
