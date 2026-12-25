package io.github.orkuntarlaci.sade

import java.text.Collator
import java.util.Locale
import kotlin.math.pow
import kotlinx.serialization.Serializable

/** Android'e bağlı olmayan, tek başına test edilebilen kurallar. */

val TR: Locale = Locale.forLanguageTag("tr")

fun turkishCollator(): Collator = Collator.getInstance(TR).apply { strength = Collator.SECONDARY }

/** "Işık" ile "isik" aynı şeyi bulsun diye metni sade harflere indirir. */
fun fold(text: String): String = buildString(text.length) {
    for (c in text.lowercase(Locale.ROOT)) when (c) {
        'ı' -> append('i')
        'ç' -> append('c')
        'ğ' -> append('g')
        'ö' -> append('o')
        'ş' -> append('s')
        'ü' -> append('u')
        'â' -> append('a')
        'î' -> append('i')
        'û' -> append('u')
        '\u0307' -> Unit // "İ" küçülünce arkasında kalan birleşik nokta
        else -> append(c)
    }
}

/** Küçük sayı daha iyi eşleşme demek; eşleşme yoksa null. */
fun matchRank(label: String, query: String): Int? {
    val q = fold(query).trim()
    if (q.isEmpty()) return null
    val l = fold(label)
    return when {
        l == q -> 0
        l.startsWith(q) -> 1
        l.split(' ', '-', '.', '_').any { it.startsWith(q) } -> 2
        l.contains(q) -> 3
        q.length >= 2 && l.split(' ').filter { it.isNotEmpty() }.map { it[0] }.joinToString("").startsWith(q) -> 4
        else -> null
    }
}

fun <T> search(items: List<T>, query: String, label: (T) -> String, score: (T) -> Double = { 0.0 }): List<T> =
    items.mapNotNull { item -> matchRank(label(item), query)?.let { it to item } }
        .sortedWith(compareBy<Pair<Int, T>> { it.first }.thenByDescending { score(it.second) }.thenBy { label(it.second).length })
        .map { it.second }

fun sectionOf(label: String): String {
    val c = label.trim().firstOrNull() ?: return "#"
    return if (c.isLetter()) c.toString().uppercase(TR) else "#"
}

/** Türkçe alfabeye göre bölümler; harfle başlamayanlar en sonda "#" altında. */
fun <T> sections(items: List<T>, label: (T) -> String): List<Pair<String, List<T>>> {
    val collator = turkishCollator()
    return items.sortedWith { a, b -> collator.compare(label(a), label(b)) }
        .groupBy { sectionOf(label(it)) }
        .toList()
        .sortedWith { a, b ->
            if (a.first == "#" || b.first == "#") (a.first == "#").compareTo(b.first == "#")
            else collator.compare(a.first, b.first)
        }
}

@Serializable
data class Usage(val score: Double, val at: Long)

private const val HALF_LIFE_MS = 7.0 * 24 * 60 * 60 * 1000

/** Puan yedi günde yarılanır: eski alışkanlıklar yavaşça listeden düşer. */
fun Usage?.now(time: Long): Double =
    if (this == null) 0.0 else score * 0.5.pow((time - at).coerceAtLeast(0) / HALF_LIFE_MS)

fun Usage?.opened(time: Long) = Usage(now(time) + 1, time)

/** "v1.10.0" > "1.9.3". Sayı olmayan ekler yok sayılır. */
fun isNewer(tag: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(tag)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** HOME ve TOP ekran boyu kadar sabit, PAGE aşağı doğru uzar. */
enum class Area { HOME, PAGE, TOP }

@Serializable
data class WidgetItem(
    val id: Int, val area: Area, val x: Int, val y: Int, val w: Int, val h: Int,
    /** Doluysa bu bir widget değil, ana ekrana konmuş uygulama ya da klasördür. */
    val app: String? = null,
) {
    fun overlaps(o: WidgetItem) = area == o.area && x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h
}

/** rows null ise alan aşağı doğru sınırsızdır (kaydırılan widget sayfası). */
fun fits(item: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int?): Boolean =
    item.x >= 0 && item.y >= 0 && item.w >= 1 && item.h >= 1 && item.x + item.w <= cols &&
        (rows == null || item.y + item.h <= rows) && all.none { it.id != item.id && it.overlaps(item) }

/** İstenen yere en yakın boş yer. */
fun nearestFree(item: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int, step: Int = 1): WidgetItem? {
    var best: WidgetItem? = null
    var distance = Int.MAX_VALUE
    for (y in 0..rows - item.h step step) for (x in 0..cols - item.w step step) {
        val d = (x - item.x) * (x - item.x) + (y - item.y) * (y - item.y)
        if (d >= distance) continue
        val c = item.copy(x = x, y = y)
        if (fits(c, all, cols, rows)) {
            best = c
            distance = d
        }
    }
    return best
}

/** 0.1.3'te hücre üçe bölündü ki widget'lar ince ayarla boyutlansın. */
fun finer(items: List<WidgetItem>): List<WidgetItem> = items.map { it.copy(x = it.x * 3, y = it.y * 3, w = it.w * 3, h = it.h * 3) }

/** Kenarları hücre cinsinden kaydırır; alanın dışına çıkmaz, [min] hücreden küçülmez. */
fun stretch(item: WidgetItem, left: Int, top: Int, right: Int, bottom: Int, cols: Int, rows: Int?, min: Int): WidgetItem {
    val endX = item.x + item.w
    val endY = item.y + item.h
    val l = (item.x + left).coerceIn(0, maxOf(0, endX - min))
    val t = (item.y + top).coerceIn(0, maxOf(0, endY - min))
    val r = (endX + right).coerceAtMost(cols).coerceAtLeast(l + min)
    val b = (endY + bottom).coerceAtMost(rows ?: Int.MAX_VALUE).coerceAtLeast(t + min)
    return item.copy(x = l, y = t, w = r - l, h = b - t)
}

/** [item] istediği yere konur, çakışanlar aşağı itilir; altta yer yoksa en yakın boşluğa geçer. Sığmıyorsa null. */
fun makeRoom(item: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int?): List<WidgetItem>? {
    if (!fits(item, emptyList(), cols, rows)) return null
    val placed = mutableListOf(item)
    val others = all.filter { it.id != item.id && it.area == item.area }.sortedBy { it.y }
    others.forEachIndexed { i, other ->
        var o = other
        while (true) o = o.copy(y = placed.filter { it.overlaps(o) }.maxOfOrNull { it.y + it.h } ?: break)
        if (rows != null && o.y + o.h > rows) {
            o = nearestFree(other, placed + others.drop(i + 1), cols, rows) ?: nearestFree(other, placed, cols, rows) ?: return null
        }
        placed += o
    }
    return placed
}

/** [from] boyutundan [to] boyutuna; tamamı sığmıyorsa sığan en büyük ara boya kadar. */
fun resized(from: WidgetItem, to: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int?): List<WidgetItem>? {
    val steps = listOf(to.x - from.x, to.y - from.y, to.w - from.w, to.h - from.h).maxOf { kotlin.math.abs(it) }
    for (k in steps downTo 1) {
        fun mid(a: Int, b: Int) = a + (b - a) * k / steps
        val x = mid(from.x, to.x)
        val y = mid(from.y, to.y)
        val c = to.copy(x = x, y = y, w = mid(from.x + from.w, to.x + to.w) - x, h = mid(from.y + from.h, to.y + to.h) - y)
        makeRoom(c, all, cols, rows)?.let { return it }
    }
    return null
}

/**
 * Saat büyüyünce ana ekranda satır azalır; altta kalanları en yakın boş yere alır. Yeniden kurulan bir
 * uygulamanın eski yeri dolmuşsa onu da kaydırır.
 * Kayda yazılmaz, yer açılınca herkes eski yerine döner.
 */
fun settle(items: List<WidgetItem>, cols: Int, rows: Int, area: Area = Area.HOME, step: Int = 1): List<WidgetItem> {
    val out = items.toMutableList()
    for (i in out.indices) {
        val item = out[i]
        if (item.area != area || fits(item, out.take(i), cols, rows)) continue
        val wanted = item.copy(w = item.w.coerceAtMost(cols), h = item.h.coerceAtMost(rows))
        // [step] uygulamaları sütun ve satırlara hizalı tutar.
        val spot = (if (item.app != null && step > 1) nearestFree(wanted, out, cols, rows, step) else null) ?: nearestFree(wanted, out, cols, rows)
        if (spot != null) out[i] = spot
    }
    return out
}

/** Uygulamaları okuma sırasıyla baştan dizer, widget'lar yerinde kalır. Yer yetmezse null. */
fun tidy(items: List<WidgetItem>, cols: Int, rows: Int, area: Area, step: Int): List<WidgetItem>? {
    val (apps, rest) = items.partition { it.area == area && it.app != null }
    val out = rest.toMutableList()
    apps.sortedWith(compareBy({ it.y }, { it.x })).forEach { i ->
        val start = i.copy(x = 0, y = 0)
        out += (0..rows - i.h step step).firstNotNullOfOrNull { y ->
            (0..cols - i.w step step).map { x -> i.copy(x = x, y = y) }.firstOrNull { fits(it, out, cols, rows) }
        } ?: firstFree(start, out, cols, rows) ?: return null
    }
    return out
}

/** 0.1.1'e kadar ana ekran 6 sütundu; uygulama sığsın diye 8 oldu. Yerleri orantılı taşır. */
fun widenHome(items: List<WidgetItem>): List<WidgetItem> = items.fold(emptyList()) { done, i ->
    if (i.area != Area.HOME) return@fold done + i
    val x = i.x * 4 / 3
    val y = i.y * 4 / 3
    val wide = i.copy(x = x, y = y, w = ((i.x + i.w) * 4 / 3 - x).coerceAtLeast(1), h = ((i.y + i.h) * 4 / 3 - y).coerceAtLeast(1))
    done + wide
}

/** [key] listede yoksa ekler, varsa taşır. [before] null ya da listede yoksa sona koyar. */
fun moveBefore(list: List<String>, key: String, before: String?): List<String> {
    val rest = list - key
    val at = if (before == null) -1 else rest.indexOf(before)
    return if (at < 0) rest + key else rest.take(at) + key + rest.drop(at)
}

fun firstFree(item: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int?): WidgetItem? {
    val sized = item.copy(w = item.w.coerceIn(1, cols), h = item.h.coerceIn(1, rows?.coerceAtLeast(1) ?: Int.MAX_VALUE))
    val lastRow = rows?.minus(sized.h) ?: (all.filter { it.area == item.area }.maxOfOrNull { it.y + it.h } ?: 0)
    for (y in 0..lastRow) for (x in 0..cols - sized.w) {
        val c = sized.copy(x = x, y = y)
        if (fits(c, all, cols, rows)) return c
    }
    return null
}

/** Yan panelde ya da sütunda duran küçük widget'ın liste anahtarı. */
const val WIDGET_PREFIX = "widget:"
fun widgetKey(id: Int) = WIDGET_PREFIX + id
fun widgetIdOf(key: String): Int? = if (key.startsWith(WIDGET_PREFIX)) key.removePrefix(WIDGET_PREFIX).toIntOrNull() else null

/** Bir uygulamanın sabitlenmiş kısayollarından hangileri kalmalı; hepsi kullanılıyorsa null. */
fun keptShortcuts(pinned: Map<String, String>, used: Set<String>): List<String>? {
    val kept = pinned.filterKeys { it in used }.values.toList()
    return if (kept.size == pinned.size) null else kept
}
