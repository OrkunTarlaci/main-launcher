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
        val i = w(1, 3, 2, 3, 2)
        assertEquals(w(1, 3, 2, 3, 2), stretch(i, 0, 0, 9, 0, 6, 4, 1))
        assertEquals("sol kenar çekilince sağ kenar oynamaz", w(1, 0, 2, 6, 2), stretch(i, -9, 0, 0, 0, 6, 4, 1))
        assertEquals("en küçük boy", w(1, 4, 2, 2, 2), stretch(i, 9, 0, 0, 0, 6, 4, 2))
        assertEquals("sayfa aşağı sınırsız", 42, stretch(i, 0, 0, 0, 40, 8, null, 1).h)
    }

    @Test fun buyuyenWidgetKomsuyuIter() {
        val a = w(1, 0, 0, 8, 2, Area.HOME)
        val all = listOf(a, w(2, 0, 2, 8, 3, Area.HOME), w(3, 0, 5, 8, 3, Area.HOME))
        val r = resized(a, a.copy(h = 4), all, 8, 12)!!.sortedBy { it.id }
        assertEquals(listOf(0, 4, 7), r.map { it.y })
        assertEquals("yer kadar büyür", 6, resized(a, a.copy(h = 9), all, 8, 12)!!.first { it.id == 1 }.h)
        assertNull("hiç yer yok", resized(a, a.copy(h = 4), all, 8, 8))
    }

    @Test fun tasinanWidgetUstundekileriIter() {
        val all = listOf(w(1, 0, 0, 8, 2, Area.HOME), w(2, 0, 2, 8, 3, Area.HOME))
        val r = makeRoom(all[1].copy(y = 0), all, 8, 12)!!.associate { it.id to it.y }
        assertEquals(mapOf(2 to 0, 1 to 3), r)
    }

    @Test fun alttaYerYoksaKomsuYanaGecer() {
        val app = w(-1, 2, 8, 2, 2, Area.HOME)
        val wide = w(1, 0, 4, 4, 6, Area.HOME)
        val r = makeRoom(wide, listOf(wide.copy(y = 0), app), 8, 10)!!
        assertEquals(wide, r[0])
        assertTrue(r.all { fits(it, r, 8, 10) })
    }

    @Test fun inceIzgaraYerlesimiKorur() = assertEquals(w(1, 3, 6, 9, 12, Area.HOME), finer(listOf(w(1, 1, 2, 3, 4, Area.HOME))).single())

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

    @Test fun tasmaVeCakismaReddedilir() {
        val all = listOf(w(1, 0, 0, 2, 2))
        assertFalse(fits(w(2, 1, 1, 2, 2), all, 8, null))
        assertFalse(fits(w(2, 7, 0, 2, 2), all, 8, null))
        assertTrue("kendisiyle çakışmaz", fits(w(1, 1, 1, 2, 2), all, 8, null))
    }

    @Test fun widgetKeysRoundTrip() {
        assertEquals(42, widgetIdOf(widgetKey(42)))
        assertEquals(null, widgetIdOf("com.example/.Main#0"))
        assertEquals(null, widgetIdOf("widget:bozuk"))
    }

    @Test fun onlyUnusedShortcutsAreUnpinned() {
        val pinned = mapOf("k1" to "a", "k2" to "b")
        assertEquals(null, keptShortcuts(pinned, setOf("k1", "k2", "x")))
        assertEquals(listOf("b"), keptShortcuts(pinned, setOf("k2")))
        assertEquals(emptyList<String>(), keptShortcuts(pinned, emptySet()))
    }

    @Test fun ustPanelAnaEkrandanBagimsizYerlesir() {
        val all = listOf(w(1, 0, 0, 8, 4, Area.HOME), w(-1, 0, 0, 2, 2, Area.TOP), w(2, 1, 1, 4, 4, Area.TOP))
        val out = settle(all, 8, 12, Area.TOP)
        assertEquals("ana ekran değişmez", all[0], out.first { it.id == 1 })
        val top = out.filter { it.area == Area.TOP }
        assertEquals(2, top.size)
        assertTrue(fits(top[1], listOf(top[0]), 8, 12))
    }

    @Test fun menuSirasiKorunur() {
        assertEquals("dokunulmadıysa hepsi", MenuItem.entries.toList(), menuOf(null))
        assertEquals(listOf(MenuItem.INFO, MenuItem.TOP), menuOf(listOf("INFO", "eski", "TOP", "INFO")))
        assertEquals(emptyList<MenuItem>(), menuOf(emptyList()))
    }

    @Test fun ustPanelSutunuDegisinceHizaliKalir() {
        fun app(id: Int, x: Int, y: Int) = w(id, x, y, 6, 6, Area.TOP).copy(app = "a$id")
        val all = (0 until 8).map { app(-it - 1, it % 4 * 6, it / 4 * 6) }
        val three = settle(all, 18, 24, Area.TOP, 6)
        assertTrue(three.all { fits(it, three, 18, 24) && it.x % 6 == 0 && it.y % 6 == 0 })
        assertEquals("genişleyince herkes yerinde", all, settle(all, 30, 24, Area.TOP, 6))
        val five = tidy(all, 30, 24, Area.TOP, 6)!!
        assertEquals(listOf(0 to 0, 6 to 0, 12 to 0, 18 to 0, 24 to 0, 0 to 6, 6 to 6, 12 to 6), five.map { it.x to it.y })
        assertEquals("yer yetmezse dokunma", null, tidy(all, 18, 12, Area.TOP, 6))
    }

    @Test fun herSurumKendiDosyasiniIndirir() {
        fun release(vararg names: String) = Release("v1", assets = names.map { Asset(it, url = "") })
        val both = release("main-launcher-1.apk", "noktasiz-main-launcher-1.apk")
        assertEquals("main-launcher-1.apk", both.apk(dots = true)?.name)
        assertEquals("noktasiz-main-launcher-1.apk", both.apk(dots = false)?.name)
        assertNull("engellenen dosyaya dönmez", release("main-launcher-1.apk").apk(dots = false))
    }
}
