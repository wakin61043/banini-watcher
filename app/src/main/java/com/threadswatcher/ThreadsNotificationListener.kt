package com.threadswatcher

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Instant mode: watches notifications posted by the Threads and Facebook apps and raises the alarm
 * when one mentions a tracked account or keyword.
 */
class ThreadsNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Prefs.log(this, "通知攔截已連線")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val isThreads = sbn.packageName == Prefs.THREADS_PKG
        val isFb = sbn.packageName in Prefs.FB_PKGS
        if (!isThreads && !isFb) return
        if (!Prefs.listenerEnabled(this)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val ticker = n.tickerText?.toString().orEmpty()
        val haystack = listOf(title, text, big, sub, ticker).filter { it.isNotEmpty() }.joinToString("\n")
        if (haystack.isEmpty()) return

        val matchAccounts = if (isFb) {
            Prefs.fbAccounts(this).mapNotNull { fbMatchToken(it) }
        } else {
            Prefs.accounts(this)
        }
        val hit = Matcher.match(haystack, matchAccounts, Prefs.keywords(this), Prefs.excludes(this))
        val source = if (isFb) "FB" else "Threads"
        Prefs.log(this, "${if (hit != null) "✅" else "·"} $source 通知：$title｜${big.ifEmpty { text }}")
        if (hit == null) return

        val fallbackTitle = if (isFb) "[FB] $hit 有新動態" else "@$hit 有新動態"
        AlarmNotifier.fire(
            this,
            title = title.ifEmpty { fallbackTitle },
            body = big.ifEmpty { text },
            url = null,
            contentIntent = n.contentIntent,
            dedupKey = "n:${sbn.key}:${haystack.hashCode()}",
        )
    }

    private fun fbMatchToken(target: String): String? {
        // Numeric profile.php?id=... won't appear in notification text; users can add the display name to keywords.
        if (target.startsWith("profile.php?", true)) return null
        if (target.startsWith("p/", true) || target.startsWith("people/", true)) return null
        return target
    }
}
