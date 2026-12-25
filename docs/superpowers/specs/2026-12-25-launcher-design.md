# Sade Launcher: tasarım

**Amaç:** POCO X7 Pro (Android 17, HyperOS 4, 1220x2712, üç tuşlu gezinme) için hafif, sade, widget desteği güçlü bir ana ekran. Kullanıcı sistem arayüzünden sıkıldı; referans görseldeki beş ekranı birebir istiyor.

**Hedefler**
- Ana ekran: arama, saat, tarih, sağda uygulama sütunu, saatin altında widget alanı.
- Yukarı: alfabetik liste ve harf çubuğu. Aşağı: sık kullanılanlar (4x6). Soldan sağa: hızlı uygulamalar ve favori kişiler. Sağdan sola: widget sayfası. Hareketler ayarlardan değişir.
- Ayarlar: görseldeki menü. Eksik izin kırmızı üçgenle gösterilir.
- Widget: ekleme, taşıma, boyutlandırma, yeniden yapılandırma, iki alan arasında taşıma.
- GitHub Releases üzerinden uygulama içi güncelleme.

**Olmayacaklar:** mor/neon süs, gereksiz açıklama metni, sürekli çalışan servis, kullanım verisini dışarı gönderme. Galeri ve dosya gezgini ayrı projeler.

**Kısıtlar:** siyah zemin varsayılan (AMOLED); internet yalnızca güncelleme için; ikon önbelleği sınırlı; bildirim noktası için yalnızca paket adı tutulur, içerik okunmaz.

**Yaklaşımlar:** Kotlin + Compose (seçilen: hızlı geliştirme, yeterli hız), klasik View (biraz az RAM, yavaş geliştirme), Flutter (kendi motoru nedeniyle ağır).

**Kendi kararlarım:** minSdk 31; Material kütüphanesi yok, yalnızca Compose Foundation; ayarlar tek JSON kaydı; sık kullanılanlar 7 günde yarılanan puanla sıralanır; yalnızca Türkçe.
