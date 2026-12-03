package com.threadswatcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager

/** Posts the full-screen alarm notification and tries to open the alarm screen directly. */
object AlarmNotifier {
    const val CH_ALARM = "alarm_v1"
    const val CH_STATUS = "status_v1"

    private val recent = LinkedHashMap<String, Long>()
    private var nextId = 1000

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_ALARM) == null) {
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            nm.createNotificationChannel(
                NotificationChannel(CH_ALARM, "新貼文警報", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "追蹤的帳號發文或留言時的全螢幕警報"
                    setSound(sound, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 800, 400, 800)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                }
            )
        }
        if (nm.getNotificationChannel(CH_STATUS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH_STATUS, "背景監控狀態", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "輪詢模式運作中的常駐通知"
                    setShowBadge(false)
                }
            )
        }
    }

    /**
     * @param url web link of the post (polling mode), opened by "打開貼文"
     * @param contentIntent Threads' own notification tap action (listener mode), preferred over url
     * @param dedupKey the same key within 10 minutes fires only once
     */
    @Synchronized
    fun fire(
        c: Context,
        title: String,
        body: String,
        url: String?,
        contentIntent: PendingIntent?,
        dedupKey: String,
    ) {
        val now = System.currentTimeMillis()
        recent.entries.removeAll { now - it.value > 10 * 60_000 }
        if (recent.containsKey(dedupKey)) return
        recent[dedupKey] = now

        ensureChannels(c)
        val id = nextId++
        val intent = Intent(c, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AlarmActivity.EXTRA_TITLE, title)
            putExtra(AlarmActivity.EXTRA_BODY, body)
            putExtra(AlarmActivity.EXTRA_URL, url)
            putExtra(AlarmActivity.EXTRA_PI, contentIntent)
            putExtra(AlarmActivity.EXTRA_NID, id)
        }
        val pi = PendingIntent.getActivity(
            c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        // Keep ringing until the user reacts, in case the system shows it as a heads-up only.
        n.flags = n.flags or Notification.FLAG_INSISTENT
        c.getSystemService(NotificationManager::class.java).notify(id, n)
        Prefs.log(c, "🔔 警報：$title｜$body")

        // While the phone is unlocked and in use, Android shows a full-screen intent as a heads-up.
        // Try to open the alarm screen directly too; the system allows it when this app may start
        // activities from the background (e.g. overlay permission granted), and ignores it otherwise.
        try {
            c.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
