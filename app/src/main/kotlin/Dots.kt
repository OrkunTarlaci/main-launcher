package io.github.orkuntarlaci.sade

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Bekleyen bildirimi olan paketler. Bildirimin içeriğine bakılmaz ve saklanmaz. */
class DotsService : NotificationListenerService() {
    override fun onListenerConnected() = refresh()
    override fun onListenerDisconnected() { state.value = emptySet() }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.counts() && sbn.packageName !in state.value) refresh()
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName in state.value) refresh()
    }

    private fun refresh() {
        state.value = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.counts() }.mapTo(HashSet()) { it.packageName }
    }

    private fun StatusBarNotification.counts() =
        isClearable && notification.flags and Notification.FLAG_GROUP_SUMMARY == 0

    companion object {
        private val state = MutableStateFlow<Set<String>>(emptySet())
        val packages: StateFlow<Set<String>> = state.asStateFlow()

        fun component(context: Context) = ComponentName(context, DotsService::class.java)
        fun allowed(context: Context) =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
    }
}
