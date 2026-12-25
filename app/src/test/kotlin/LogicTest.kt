package io.github.orkuntarlaci.sade

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private fun find(q: String, vararg labels: String) = search(labels.toList(), q, { it })

    @Test fun turkceHarflerIkiYondeBulunur() {
        assertEquals(listOf("Işık"), find("isik", "Işık", "Saat"))
        assertEquals(listOf("İşCep"), find("iş", "İşCep", "Saat"))
        assertEquals(listOf("Instagram"), find("ınsta", "Instagram"))
        assertEquals(listOf("Çiçeksepeti"), find("CICEK", "Çiçeksepeti"))
    }

    @Test fun basiEslesenOnceGelir() =
        assertEquals(listOf("Play Store", "Google Play", "Display"), find("play", "Display", "Google Play", "Play Store"))

    @Test fun esitlikteCokKullanilanOnceGelir() =
        assertEquals(listOf("Clash B", "Clash A"), search(listOf("Clash A", "Clash B"), "cla", { it }) { if (it.endsWith("B")) 5.0 else 0.0 })

    @Test fun bosAramaSonucVermez() = assertTrue(find("  ", "Saat").isEmpty())

    @Test fun bolumlerTurkceSirali() {
        val s = sections(listOf("Zara", "Çiçek", "1Password", "Camera", "İşCep", "Instagram", "Şok", "Saat", "armut"), { it })
        assertEquals(listOf("A", "C", "Ç", "I", "İ", "S", "Ş", "Z", "#"), s.map { it.first })
    }

    @Test fun puanYediGundeYarilanir() {
        val week = 7L * 24 * 60 * 60 * 1000
        assertEquals(0.5, Usage(1.0, 0).now(week), 1e-9)
        assertEquals(1.5, Usage(1.0, 0).opened(week).score, 1e-9)
        assertEquals("saat geri alınırsa puan şişmez", 1.0, Usage(1.0, 1000).now(0), 1e-9)
    }

    @Test fun surumKarsilastirma() {
        assertTrue(isNewer("v0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.1", "1.0"))
        assertFalse(isNewer("v1.0.0", "1.0"))
        assertFalse(isNewer("v0.9.0", "0.10.0"))
        assertFalse(isNewer("bozuk", "0.1.0"))
    }

    private fun w(id: Int, x: Int, y: Int, w: Int, h: Int, a: Area = Area.PAGE) = WidgetItem(id, a, x, y, w, h)

    @Test fun widgetIlkBosYereGider() {
        val all = listOf(w(1, 0, 0, 4, 2))
        assertEquals(w(2, 4, 0, 4, 2), firstFree(w(2, 0, 0, 4, 2), all, 8, null))
        assertEquals(w(2, 0, 2, 8, 3), firstFree(w(2, 0, 0, 8, 3), all, 8, null))
        assertEquals("öbür alan engellemez", 0, firstFree(w(2, 0, 0, 4, 2, Area.HOME), all, 6, 4)!!.x)
    }

    @Test fun yerYoksaNull() = assertNull(firstFree(w(2, 0, 0, 2, 2), listOf(w(1, 0, 0, 6, 4)), 6, 4))

    @Test fun genisWidgetAlanaSigdirilir() = assertEquals(6, firstFree(w(1, 0, 0, 9, 2), emptyList(), 6, 4)!!.w)

    @Test fun boyutlandirmaKenardaDurur() {
        assertEquals(w(1, 3, 2, 3, 2), clamp(w(1, 3, 2, 9, 9), 6, 4))
        assertEquals(w(1, 0, 0, 2, 2), clamp(w(1, -2, -1, 2, 2), 6, 4))
        assertEquals("sayfa aşağı sınırsız", 40, clamp(w(1, 0, 0, 2, 40), 8, null).h)
    }

    @Test fun enYakinBosYereKonur() {
        val all = listOf(w(1, 0, 0, 4, 2, Area.HOME))
        val app = w(-1, 1, 0, 2, 2, Area.HOME)
        assertEquals(1 to 2, nearestFree(app, all, 8, 6)!!.let { it.x to it.y })
        assertNull(nearestFree(app, listOf(w(1, 0, 0, 8, 6, Area.HOME)), 8, 6))
        assertNull("alandan büyük", nearestFree(app, emptyList(), 8, 1))
    }

    @Test fun saatBuyuyunceAlttakilerSigar() {
        val all = listOf(w(1, 0, 0, 8, 4, Area.HOME), w(-1, 6, 10, 2, 2, Area.HOME), w(-2, 6, 8, 2, 2, Area.HOME))
        val s = settle(all, 8, 10)
        assertTrue(s.all { fits(it, s, 8, 10) })
        assertEquals("sığan yerinde kalır", all[0] to all[2], s[0] to s[2])
        assertEquals(all, settle(all, 8, 12))
        val clash = listOf(w(1, 0, 0, 4, 4, Area.HOME), w(-1, 2, 2, 2, 2, Area.HOME))
        assertTrue(settle(clash, 8, 12).let { r -> r[0] == clash[0] && fits(r[1], r, 8, 12) })
        val full = listOf(w(1, 0, 0, 8, 4, Area.HOME), w(-1, 0, 4, 2, 2, Area.HOME))
        assertEquals("yer yoksa kaybolmaz", full, settle(full, 8, 4))
    }

    @Test fun eskiAnaEkranCakismadanGenisler() {
        val old = listOf(w(1, 0, 0, 3, 3, Area.HOME), w(2, 3, 0, 3, 2, Area.HOME), w(3, 0, 3, 6, 2, Area.HOME), w(4, 5, 5, 3, 3))
        val new = widenHome(old)
        assertTrue(new.all { fits(it, new, 8, null) })
        assertEquals("sayfa değişmez", old[3], new[3])
    }

    @Test fun listedeTasima() {
        val l = listOf("a", "b", "c")
        assertEquals(listOf("c", "a", "b"), moveBefore(l, "c", "a"))
        assertEquals(listOf("b", "c", "a"), moveBefore(l, "a", null))
        assertEquals(listOf("a", "x", "b", "c"), moveBefore(l, "x", "b"))
        assertEquals("komşu kaldırılmışsa sona", listOf("a", "b", "c", "x"), moveBefore(l, "x", "yok"))
    }

    @Test fun sikKullanilanBirakildigiYerdeKalir() {
        assertEquals(listOf("a", "x"), pinAt(listOf("a", "b", "c"), emptyList(), "x", 1))
        assertEquals(listOf("x", "a", "b"), pinAt(listOf("a", "b", "c"), listOf("a", "b"), "x", 0))
        assertEquals("ekranda olmayan sabit kaybolmaz", listOf("x", "z"), pinAt(listOf("a"), listOf("z"), "x", 0))
    }

    @Test fun tasmaVeCakismaReddedilir() {
        val all = listOf(w(1, 0, 0, 2, 2))
        assertFalse(fits(w(2, 1, 1, 2, 2), all, 8, null))
        assertFalse(fits(w(2, 7, 0, 2, 2), all, 8, null))
        assertTrue("kendisiyle çakışmaz", fits(w(1, 1, 1, 2, 2), all, 8, null))
    }
}
