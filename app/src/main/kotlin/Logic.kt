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

enum class Area { HOME, PAGE }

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

/** Kenardan taşan taşıma ve boyutlandırmayı alanın içine çeker. */
fun clamp(item: WidgetItem, cols: Int, rows: Int?): WidgetItem {
    val x = item.x.coerceIn(0, cols - 1)
    val y = item.y.coerceIn(0, (rows ?: Int.MAX_VALUE) - 1)
    return item.copy(x = x, y = y, w = item.w.coerceIn(1, cols - x), h = item.h.coerceIn(1, rows?.minus(y) ?: Int.MAX_VALUE))
}

/** İstenen yere en yakın boş yer. */
fun nearestFree(item: WidgetItem, all: List<WidgetItem>, cols: Int, rows: Int): WidgetItem? {
    var best: WidgetItem? = null
    var distance = Int.MAX_VALUE
    for (y in 0..rows - item.h) for (x in 0..cols - item.w) {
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

/**
 * Saat büyüyünce ana ekranda satır azalır; altta kalanları en yakın boş yere alır. Yeniden kurulan bir
 * uygulamanın eski yeri dolmuşsa onu da kaydırır.
 * Kayda yazılmaz, yer açılınca herkes eski yerine döner.
 */
fun settle(items: List<WidgetItem>, cols: Int, rows: Int): List<WidgetItem> {
    val out = items.toMutableList()
    for (i in out.indices) {
        val item = out[i]
        if (item.area != Area.HOME || fits(item, out.take(i), cols, rows)) continue
        nearestFree(item.copy(h = item.h.coerceAtMost(rows)), out, cols, rows)?.let { out[i] = it }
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

/**
 * Sık kullanılanlarda elle sıralama. [others] ekranda görünen diğer öğelerdir. Bırakılan yere kadar olanlar
 * sabitlenir; yoksa kullanım sırası değişince öğe bırakıldığı yerden kayardı.
 */
fun pinAt(others: List<String>, pinned: List<String>, key: String, index: Int): List<String> {
    val order = others.take(index) + key + others.drop(index)
    val lastPinned = order.indexOfLast { it in pinned || it == key }
    return order.take(lastPinned + 1) + (pinned - order.toSet())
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
