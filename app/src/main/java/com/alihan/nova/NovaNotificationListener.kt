package com.alihan.nova

import android.app.Notification
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Gelen bildirimleri yakalar ve Nova'ya iletir (Nova sesli özetler). */
class NovaNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile var connected = false
    }

    private val recent = LinkedHashMap<String, Long>()

    private val skipPackages = setOf(
        "android", "com.android.systemui", "com.android.phone", "com.samsung.android.incallui",
        "com.google.android.dialer", "com.samsung.android.dialer", "com.android.server.telecom",
        "com.android.providers.downloads", "com.samsung.android.lool", "com.android.vending",
        "com.google.android.gms", "com.samsung.android.app.smartcapture", "com.android.settings"
    )

    private val skipCategories = setOf(
        Notification.CATEGORY_CALL, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_NAVIGATION,
        Notification.CATEGORY_ALARM, Notification.CATEGORY_STATUS
    )

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { connected = false }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            handle(sbn)
        } catch (t: Throwable) {
            CrashLog.soft(this, t, "bildirim okuma")
        }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.packageName in skipPackages) return
        val n = sbn.notification ?: return
        if (sbn.isOngoing) return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (n.category != null && n.category in skipCategories) return

        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = (big ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()).orEmpty().trim()
        if (title.isEmpty() && text.isEmpty()) return

        // Aynı bildirim tekrar tekrar güncellenirse bir kez oku
        val sig = sbn.packageName + "|" + title + "|" + text
        val now = SystemClock.elapsedRealtime()
        val it = recent.entries.iterator()
        while (it.hasNext()) if (now - it.next().value > 10 * 60_000) it.remove()
        if (recent.containsKey(sig)) return
        recent[sig] = now

        val app = try {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Throwable) {
            sbn.packageName.substringAfterLast('.')
        }

        NovaService.instance?.onNotification(sbn.packageName, app, title, text)
    }
}
