package com.threadswatcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView

/** Full-screen alarm shown over the lock screen; rings and vibrates until dismissed. */
class AlarmActivity : Activity() {
    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_URL = "url"
        const val EXTRA_PI = "content_pi"
        const val EXTRA_NID = "nid"
        private const val AUTO_STOP_MS = 90_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val notificationIds = mutableSetOf<Int>()
    private var url: String? = null
    private var contentPi: PendingIntent? = null
    private lateinit var tvTitle: TextView
    private lateinit var tvBody: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_alarm)
        EdgeInsets.apply(findViewById(R.id.root))
        tvTitle = findViewById(R.id.tvTitle)
        tvBody = findViewById(R.id.tvBody)
        findViewById<Button>(R.id.btnOpen).setOnClickListener { openPost() }
        findViewById<Button>(R.id.btnDismiss).setOnClickListener { finish() }
        show(intent)
        startAlert()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(intent)
        if (player == null) startAlert()
    }

    private fun show(i: Intent) {
        tvTitle.text = i.getStringExtra(EXTRA_TITLE) ?: "Threads 新動態"
        tvBody.text = i.getStringExtra(EXTRA_BODY).orEmpty()
        url = i.getStringExtra(EXTRA_URL)
        contentPi = if (Build.VERSION.SDK_INT >= 33) {
            i.getParcelableExtra(EXTRA_PI, PendingIntent::class.java)
        } else {
            @Suppress("DEPRECATION")
            i.getParcelableExtra(EXTRA_PI)
        }
        val nid = i.getIntExtra(EXTRA_NID, -1)
        if (nid >= 0) {
            notificationIds += nid
            // Silence the insistent notification sound; this screen plays its own.
            getSystemService(NotificationManager::class.java).cancel(nid)
        }
    }

    private fun startAlert() {
        stopAlert()
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            null
        }
        vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 500), 0))
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopAlert() }, AUTO_STOP_MS)
    }

    private fun stopAlert() {
        player?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
    }

    private fun openPost() {
        stopAlert()
        var opened = false
        contentPi?.let { pi ->
            try {
                val opts = if (Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        ).toBundle()
                } else {
                    null
                }
                pi.send(this, 0, null, null, null, null, opts)
                opened = true
            } catch (_: Exception) {
            }
        }
        if (!opened && url != null) {
            try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                opened = true
            } catch (_: Exception) {
            }
        }
        if (!opened) {
            packageManager.getLaunchIntentForPackage(Prefs.THREADS_PKG)?.let { startActivity(it) }
        }
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopAlert()
        val nm = getSystemService(NotificationManager::class.java)
        notificationIds.forEach { nm.cancel(it) }
        super.onDestroy()
    }
}
