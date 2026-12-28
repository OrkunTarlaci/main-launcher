package io.github.orkuntarlaci.sade

import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class DockSide(val title: String) { RIGHT("Sağ"), LEFT("Sol"), BOTTOM("Alt") }

enum class IconShape(val title: String) { SYSTEM("Sistem"), ROUND("Daire"), SOFT("Yumuşak kare") }

enum class Speed(val title: String, val stiffness: Float) { SLOW("Yavaş", 500f), NORMAL("Normal", 1500f), FAST("Hızlı", 3000f), OFF("Kapalı", 0f) }

enum class WebEngine(val title: String, val url: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCK("DuckDuckGo", "https://duckduckgo.com/?q="),
    BRAVE("Brave", "https://search.brave.com/search?q="),
    YANDEX("Yandex", "https://yandex.com.tr/search/?text="),
}

enum class Action(val title: String) {
    NONE("Hiçbir şey"),
    LIST("Uygulama listesi"),
    FAVORITES("Üst panel"),
    SIDE("Yan panel"),
    /** Eski sürümde widget konmuş sayfa; boşsa hiçbir yerde görünmez. */
    WIDGETS("Widget sayfası"),
    SEARCH("Arama"),
    NOTIFICATIONS("Bildirimleri aç"),
    SETTINGS("Launcher ayarları"),
}

/** Uygulamaya basılı tutunca açılan menünün satırları. */
enum class MenuItem(val title: String) {
    SHORTCUTS("Uygulamanın kısayolları"),
    HOME("Ana ekrana ekle"),
    DOCK("Kenar sütununa ekle"),
    SIDE("Yan panele ekle"),
    TOP("Üst panele ekle"),
    HIDE("Listeden gizle"),
    INFO("Uygulama bilgisi"),
    REMOVE("Kaldır"),
}

/** Kayıtlı sıra; hiç değiştirilmediyse hepsi. Tanınmayan ve yinelenen adlar düşer. */
fun menuOf(saved: List<String>?): List<MenuItem> =
    saved?.mapNotNull { name -> MenuItem.entries.find { it.name == name } }?.distinct() ?: MenuItem.entries

@Immutable
@Serializable
data class Folder(val id: String, val name: String, val apps: List<String> = emptyList())

@Immutable
@Serializable
data class Settings(
    val homeSearch: Boolean = true,
    val homeClock: Boolean = true,
    val homeDate: Boolean = true,
    val clockSize: Int = 68,
    val dateSize: Int = 22,
    val dockSide: DockSide = DockSide.RIGHT,
    val dockIcon: Int = 40,
    val dockListButton: Boolean = true,
    val listColumns: Int = 4,
    val listLetters: Boolean = true,
    val searchContacts: Boolean = true,
    val searchWeb: Boolean = true,
    val webEngine: WebEngine = WebEngine.GOOGLE,
    val wallpaper: Boolean = false,
    val lockWidgets: Boolean = false,
    val iconSize: Int = 48,
    val iconShape: IconShape = IconShape.ROUND,
    val labels: Boolean = true,
    val dots: Boolean = true,
    val swipeUp: Action = Action.LIST,
    val swipeDown: Action = Action.FAVORITES,
    val swipeRight: Action = Action.SIDE,
    val swipeLeft: Action = Action.WIDGETS,
    val doubleTap: Action = Action.NONE,
    val speed: Speed = Speed.NORMAL,
    val haptics: Boolean = true,
    val sideContacts: Boolean = true,
    val autoUpdateCheck: Boolean = true,
    /** null: henüz seçilmedi, ilk açılışta varsayılanlar konur. */
    val dock: List<String>? = null,
    val side: List<String>? = null,
    val hidden: Set<String> = emptySet(),
    /** [MenuItem] adları. null: kullanıcı menüye dokunmadı. */
    val menu: List<String>? = null,
    val folders: List<Folder> = emptyList(),
    val topColumns: Int = 4,
    val topRows: Int = 8,
    val topIcon: Int = 52,
)

fun Settings.without(key: String) = copy(dock = dock?.minus(key), side = side?.minus(key))

val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** Tek bir değeri JSON olarak saklar. Okunamayan kayıt launcher'ı düşürmez, varsayılana döner. */
class Store<T>(
    private val prefs: SharedPreferences,
    private val key: String,
    private val serializer: KSerializer<T>,
    default: T,
) {
    private val state = MutableStateFlow(
        prefs.getString(key, null)?.let { text ->
            runCatching { json.decodeFromString(serializer, text) }
                .onFailure { Log.w("MainLauncher", "$key okunamadı, varsayılan kullanılıyor", it) }
                .getOrNull()
        } ?: default,
    )
    val flow: StateFlow<T> = state.asStateFlow()
    val value: T get() = state.value

    @Synchronized
    fun update(change: (T) -> T) {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        prefs.edit { putString(key, json.encodeToString(serializer, next)) }
    }
}
