package io.github.orkuntarlaci.sade

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings as SystemSettings
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class AppEntry(
    val key: String, val label: String, val component: ComponentName, val user: UserHandle,
    /** Doluysa bu bir uygulama değil, uygulamanın ana ekrana eklediği kısayoldur. */
    val shortcut: String? = null,
) {
    val packageName: String get() = component.packageName
}

const val FOLDER_PREFIX = "folder:"
const val SHORTCUT_PREFIX = "shortcut:"

/** Kurulu uygulamaların canlı listesi. */
class Apps(private val app: App) {
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val users = app.getSystemService(UserManager::class.java)
    private val state = MutableStateFlow<List<AppEntry>>(emptyList())
    val all: StateFlow<List<AppEntry>> = state.asStateFlow()
    private val pins = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Uygulamaların eklettiği kısayollar. Launcher varsayılan değilken Android bunları vermez, liste boş kalır. */
    val pinned: StateFlow<List<AppEntry>> = pins.asStateFlow()
    private val refresh = Channel<Unit>(Channel.CONFLATED)

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                if (pins.value.any { it.packageName == packageName }) changed(packageName)
            }
            override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = changed(*names)
            override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = changed(*names)
        })
        app.scope.launch {
            for (unused in refresh) {
                reload()
                reloadPinned()
            }
        }
        refresh.trySend(Unit)
    }

    /** Launcher yeni varsayılan olduysa kısayollar ancak şimdi okunabilir. */
    fun refresh() { refresh.trySend(Unit) }

    fun entry(info: ShortcutInfo) = AppEntry(
        "$SHORTCUT_PREFIX${info.`package`}/${info.id}#${users.getSerialNumberForUser(info.userHandle)}",
        (info.shortLabel ?: info.longLabel ?: info.id).toString(),
        info.activity ?: ComponentName(info.`package`, ""), info.userHandle, info.id,
    )

    private suspend fun reloadPinned() {
        pins.value = withContext(Dispatchers.IO) {
            if (!launcherApps.hasShortcutHostPermission()) return@withContext emptyList()
            val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            launcherApps.profiles.flatMap { user -> runCatching { launcherApps.getShortcuts(query, user) }.getOrNull().orEmpty().map(::entry) }
        }
    }

    fun shortcutInfo(entry: AppEntry): ShortcutInfo? {
        val query = LauncherApps.ShortcutQuery().setPackage(entry.packageName).setShortcutIds(listOf(entry.shortcut!!))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        return runCatching { launcherApps.getShortcuts(query, entry.user) }.getOrNull()?.firstOrNull()
    }

    /** Hiçbir yerde durmayan kısayolu bırakır; ekleyen uygulama da artık ekli olmadığını görür. */
    fun releaseUnused() {
        val s = app.settings.value
        val used = (s.dock.orEmpty() + s.side.orEmpty() + s.folders.flatMap { it.apps } + app.widgetItems.value.mapNotNull { it.app }).toSet()
        pins.value.groupBy { it.packageName to it.user }.forEach { (from, list) ->
            val kept = keptShortcuts(list.associate { it.key to it.shortcut!! }, used) ?: return@forEach
            runCatching { launcherApps.pinShortcuts(from.first, kept, from.second) }.onFailure { app.fail("Kısayol kaldırılamadı", it) }
            refresh()
        }
    }

    private fun changed(vararg packages: String) {
        packages.forEach(app.icons::forget)
        refresh.trySend(Unit)
    }

    private suspend fun reload() {
        val list = withContext(Dispatchers.IO) {
            val collator = turkishCollator()
            launcherApps.profiles.flatMap { user ->
                val serial = users.getSerialNumberForUser(user)
                runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList()).map {
                    val label = if (it.componentName.packageName == app.packageName) "Ayarlar" else it.label.toString().trim()
                    AppEntry(it.componentName.key(serial), label.ifEmpty { it.componentName.packageName }, it.componentName, user)
                }
            }.sortedWith { a, b -> collator.compare(a.label, b.label) }
        }
        if (list.isEmpty()) return
        if (app.settings.value.dock == null) withContext(Dispatchers.IO) { chooseDefaults(list) }
        state.value = list
    }

    /** İlk açılışta sütun boş kalmasın: telefonun varsayılanları ve yaygın uygulamalar. */
    private fun chooseDefaults(list: List<AppEntry>) {
        val mine = list.filter { it.user == Process.myUserHandle() && it.packageName != app.packageName }
        val byPackage = mine.groupBy { it.packageName }
        fun handler(intent: Intent) = app.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        fun pick(vararg packages: String?) = packages.mapNotNull { byPackage[it]?.first()?.key }
        val dock = pick(
            handler(Intent(Intent.ACTION_DIAL)),
            handler(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
            handler(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
            handler(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            handler(Intent(Intent.ACTION_VIEW).setType("image/*")),
            "com.whatsapp", "com.spotify.music", "com.brave.browser", "com.instagram.android", "com.openai.chatgpt",
        ).distinct().take(10)
        val side = (
            pick(
                "com.google.android.apps.maps", "com.google.android.gm", "com.google.android.youtube",
                "com.google.android.calendar", "com.zhiliaoapp.musically", "com.sahibinden", "com.anydesk.anydeskandroid",
            ) + mine.map { it.key }
            ).distinct().filter { it !in dock }.take(12)
        app.settings.update { it.copy(dock = dock, side = side) }
    }

    fun launch(entry: AppEntry, bounds: Rect? = null, options: Bundle? = null) {
        if (entry.shortcut != null) {
            runCatching { launcherApps.startShortcut(entry.packageName, entry.shortcut, bounds, options, entry.user) }
                .onFailure { app.fail("${entry.label} açılamadı", it) }
            return
        }
        runCatching { launcherApps.startMainActivity(entry.component, entry.user, bounds, options) }
            .onSuccess { app.usage.update { it + (entry.key to it[entry.key].opened(System.currentTimeMillis())) } }
            .onFailure { app.fail("${entry.label} açılamadı", it) }
    }

    fun info(entry: AppEntry) {
        runCatching { launcherApps.startAppDetailsActivity(entry.component, entry.user, null, null) }
            .onFailure { app.fail("Uygulama bilgisi açılamadı", it) }
    }

    fun uninstall(entry: AppEntry) = app.open(
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", entry.packageName, null)).putExtra(Intent.EXTRA_USER, entry.user),
    )

    /** Android kısayolları yalnızca varsayılan launcher'a verir. */
    suspend fun shortcuts(entry: AppEntry): List<ShortcutInfo> = withContext(Dispatchers.IO) {
        if (!launcherApps.hasShortcutHostPermission()) return@withContext emptyList()
        val query = LauncherApps.ShortcutQuery().setPackage(entry.packageName).setActivity(entry.component).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
        )
        runCatching { launcherApps.getShortcuts(query, entry.user) }.getOrNull().orEmpty().sortedBy { it.rank }.take(5)
    }

    fun start(shortcut: ShortcutInfo) {
        runCatching { launcherApps.startShortcut(shortcut, null, null) }.onFailure { app.fail("Kısayol açılamadı", it) }
    }
}

fun Context.fail(message: String, cause: Throwable? = null) {
    Log.w("MainLauncher", message, cause)
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.open(intent: Intent, failure: String = "Bunu açacak uygulama yok") {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { fail(failure, it) }
}

fun Context.isDefaultHome(): Boolean = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

fun Context.openHomeSettings() = open(Intent(SystemSettings.ACTION_HOME_SETTINGS))
