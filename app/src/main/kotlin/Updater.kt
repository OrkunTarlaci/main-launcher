package io.github.orkuntarlaci.sade

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Asset(
    val name: String,
    val size: Long = 0,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String,
)

@Serializable
data class Release(@SerialName("tag_name") val tag: String, val body: String? = null, val assets: List<Asset> = emptyList()) {
    /** Noktasız sürüm yalnız kendi dosyasını alır; yoksa güncelleme yok sayılır. */
    fun apk(dots: Boolean): Asset? = assets.firstOrNull { it.name.endsWith(".apk") && it.name.startsWith("noktasiz-") != dots }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** GitHub Releases'taki son sürümü bulur, indirir, doğrular ve Android'in kurulum ekranına verir. */
class Updater(private val app: App) {
    private val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val flow = state.asStateFlow()
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val busy get() = state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading }

    /** Ayrı bir arka plan işi yok: launcher açıkken, en çok günde bir. */
    fun checkIfDue() {
        val now = System.currentTimeMillis()
        if (!app.settings.value.autoUpdateCheck || now - prefs.getLong("checked", 0) < DAY) return
        check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        if (busy) return
        state.value = UpdateState.Checking
        app.scope.launch {
            state.value = try {
                val release = withContext(Dispatchers.IO) { latest() }
                prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
                if (release?.apk(BuildConfig.DOTS) != null && isNewer(release.tag, BuildConfig.VERSION_NAME)) UpdateState.Available(release) else UpdateState.Current
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainLauncher", "Güncelleme denetlenemedi", e)
                if (quiet) UpdateState.Idle else UpdateState.Failed("GitHub'a ulaşılamadı. İnternet bağlantını kontrol et.")
            }
        }
    }

    fun download(release: Release) {
        if (busy) return
        val asset = release.apk(BuildConfig.DOTS) ?: return
        state.value = UpdateState.Downloading(release, 0)
        app.scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    fetch(asset) { state.value = UpdateState.Downloading(release, it) }.also(::verify)
                }
                state.value = UpdateState.Installing(release)
                withContext(Dispatchers.IO) { install(file) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Rejected) {
                state.value = UpdateState.Failed(e.message!!)
            } catch (e: Exception) {
                Log.w("MainLauncher", "Güncelleme indirilemedi", e)
                state.value = UpdateState.Failed("İndirme tamamlanamadı. Tekrar dene.")
            }
        }
    }

    fun installFinished(message: String?) {
        state.value = if (message == null) UpdateState.Idle else UpdateState.Failed(message)
    }

    private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Main-Launcher")
    }

    private fun latest(): Release? {
        val c = connect("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            return when (c.responseCode) {
                200 -> json.decodeFromString(Release.serializer(), c.inputStream.bufferedReader().readText())
                404 -> null // Henüz sürüm yayınlanmamış
                else -> throw IOException("HTTP ${c.responseCode}")
            }
        } finally {
            c.disconnect()
        }
    }

    private fun fetch(asset: Asset, progress: (Int) -> Unit): File {
        val file = File(app.cacheDir, "update.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        val c = connect(asset.url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            var done = 0L
            var shown = 0
            c.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        hash.update(buffer, 0, n)
                        done += n
                        val percent = if (asset.size > 0) (done * 100 / asset.size).toInt().coerceAtMost(100) else 0
                        if (percent != shown) progress(percent.also { shown = it })
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        val expected = asset.digest?.removePrefix("sha256:")
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        if (expected != null && !expected.equals(actual, ignoreCase = true)) reject(file, "İndirilen dosya bozuk. Tekrar dene.")
        return file
    }

    private class Rejected(message: String) : Exception(message)

    private fun reject(file: File, message: String): Nothing {
        file.delete()
        throw Rejected(message)
    }

    /** Paket adı, imza ve sürüm bizimkiyle uyuşmuyorsa kurulum hiç başlamaz. */
    private fun verify(file: File) {
        val pm = app.packageManager
        val new = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: reject(file, "İndirilen dosya geçerli bir uygulama değil.")
        val mine = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (new.packageName != mine.packageName || new.signers().isEmpty() || new.signers() != mine.signers()) {
            reject(file, "Dosyanın imzası bu uygulamayla uyuşmuyor, kurulmadı.")
        }
        if (new.longVersionCode <= mine.longVersionCode) reject(file, "İndirilen sürüm kurulu olandan yeni değil.")
    }

    private fun PackageInfo.signers() = signingInfo?.apkContentsSigners.orEmpty().mapTo(HashSet()) { it.toCharsString() }

    private fun install(file: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result = PendingIntent.getBroadcast(
                app, id, Intent(app, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(result.intentSender)
        }
        file.delete()
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = context.app.updater
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { context.open(it, "Kurulum ekranı açılamadı") }
            PackageInstaller.STATUS_SUCCESS -> updater.installFinished(null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.installFinished("Kurulum iptal edildi.")
            else -> {
                Log.w("MainLauncher", "Kurulum başarısız: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                updater.installFinished("Kurulum tamamlanamadı.")
            }
        }
    }
}
