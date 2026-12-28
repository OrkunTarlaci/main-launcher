# Testleri çalıştırır, imzalı APK'yı derler ve GitHub sürümü olarak yayınlar.
param([string]$Notlar = "")
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr" }

$gradle = Get-Content "app\build.gradle.kts" -Raw
if ($gradle -notmatch 'versionName = "([^"]+)"') { throw "versionName bulunamadı" }
$surum = $Matches[1]
if (git status --porcelain) { throw "Kaydedilmemiş değişiklik var. Önce commit et." }

& .\gradlew.bat testDebugUnitTest assembleRelease assembleNoktasiz
if ($LASTEXITCODE -ne 0) { throw "Derleme veya test başarısız" }
$apk = "app\build\outputs\apk\release\app-release.apk"
$noktasiz = "app\build\outputs\apk\noktasiz\app-noktasiz.apk"
if (-not (Test-Path $apk) -or -not (Test-Path $noktasiz)) { throw "İmzalı APK yok. ~\.android\sade-release.properties dosyasını kontrol et." }

git push
if ($LASTEXITCODE -ne 0) { throw "Kod GitHub'a gönderilemedi" }
$hedef = "app\build\main-launcher-$surum.apk"
Copy-Item $apk $hedef -Force
# Adı "noktasiz-" ile başlamalı: uygulama kendi dosyasını buradan tanır, eski sürümler de ilk sıradaki normal dosyayı alır.
$hedef2 = "app\build\noktasiz-main-launcher-$surum.apk"
Copy-Item $noktasiz $hedef2 -Force
gh release create "v$surum" $hedef --title "Main Launcher $surum" --notes $Notlar
if ($LASTEXITCODE -ne 0) { throw "Sürüm yayınlanamadı" }
gh release upload "v$surum" $hedef2
if ($LASTEXITCODE -ne 0) { throw "Noktasız APK yüklenemedi" }
