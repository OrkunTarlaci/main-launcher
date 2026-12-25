package io.github.orkuntarlaci.sade

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("sade", Context.MODE_PRIVATE) }

    val settings by lazy { Store(prefs, "settings", Settings.serializer(), Settings()) }
    val widgetItems by lazy {
        Store(prefs, "widgets", ListSerializer(WidgetItem.serializer()), emptyList()).also {
            if (!prefs.getBoolean("home8", false)) {
                it.update(::widenHome)
                prefs.edit { putBoolean("home8", true) }
            }
            if (!prefs.getBoolean("grid24", false)) {
                it.update(::finer)
                prefs.edit { putBoolean("grid24", true) }
            }
        }
    }
    val usage by lazy { Store(prefs, "usage", MapSerializer(String.serializer(), Usage.serializer()), emptyMap()) }
    val icons by lazy { Icons(this) }
    val apps by lazy { Apps(this) }
    val widgets by lazy { Widgets(this) }
    val contacts by lazy { Contacts(this) }
    val updater by lazy { Updater(this) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Ana ekran gizlenince ikonlar kalsın ki dönüş anında olsun; sistem sıkışınca bırak.
        if (level >= TRIM_MEMORY_BACKGROUND) icons.trim()
    }
}

val Context.app: App get() = applicationContext as App
