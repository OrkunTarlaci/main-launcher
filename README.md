# Main Launcher

Android 12 ve üzeri için hafif bir ana ekran. POCO X7 Pro (HyperOS 4, Android 17) için yazıldı.

| Hareket | Açılan |
|---|---|
| Yukarı kaydır | Alfabetik uygulama listesi |
| Aşağı kaydır | Üst panel: uygulama ve widget'ları istediğin yere koy |
| Soldan sağa | Hızlı uygulamalar ve favori kişiler |
| Sağdan sola | Widget sayfası |
| Boş yere basılı tut | Widget ekleme ve ayarlar |
| Uygulamayı basılı tutup sürükle | Ana ekrana, sütuna, üst panele veya yan panele taşıma |
| Saate basılı tut | Saat ve tarih boyutu |

Hareketler ve uygulamaya basılı tutunca açılan menü ayarlardan değiştirilebilir. Bir widget basılı tutup sürüklenerek taşınır. Basılı tutup bırakınca kenarlarından boyutlanır veya silinir.

Uygulamaların "ana ekrana ekle" isteği desteklenir. Simge veya küçük widget yan panele, üst panele, kenar sütununa ya da ana ekrana konabilir. Küçük widget'lar uygulamaların arasında simge gibi durur ve canlı güncellenir.

## İzinler

- **Kişiler:** favori kişiler ve aramada kişiler. İsteğe bağlı.
- **Bildirim erişimi:** ikonlardaki nokta. Yalnızca hangi uygulamanın bildirimi olduğuna bakılır. İsteğe bağlı. Play Protect bu erişimi içeren uygulamayı dışarıdan kurarken engelleyebilir; `noktasiz-` ile başlayan APK bu erişimi hiç içermez.
- **İnternet:** yalnızca bu depodaki yeni sürümü denetlemek ve indirmek için.

## Derleme

```
./gradlew testDebugUnitTest assembleRelease
```

Sürüm imzası `~/.android/sade-release.properties` dosyasından okunur (`storeFile`, `storePassword`, `keyAlias`). Dosya yoksa APK imzasız çıkar.

## Yeni sürüm yayınlama

1. `app/build.gradle.kts` içinde `versionCode` ve `versionName` değerlerini artır.
2. `yayinla.ps1` betiğini çalıştır. Testleri çalıştırır, APK'yı derler ve GitHub'da `v<sürüm>` etiketiyle yayınlar.

Telefondaki uygulama yeni sürümü Ayarlar > Güncelleme bölümünde gösterir. Aynı anahtarla imzalanmamış dosyayı kurmaz.
