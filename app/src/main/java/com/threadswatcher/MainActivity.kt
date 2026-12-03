package com.threadswatcher

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var etAccounts: EditText
    private lateinit var etFbAccounts: EditText
    private lateinit var etKeywords: EditText
    private lateinit var etExcludes: EditText
    private lateinit var etInterval: EditText
    private lateinit var cbListener: CheckBox
    private lateinit var cbPoll: CheckBox
    private lateinit var cbReplies: CheckBox
    private lateinit var tvPerm: TextView
    private lateinit var tvLog: TextView

    private val refreshLoop = object : Runnable {
        override fun run() {
            tvLog.text = Prefs.logText(this@MainActivity).ifEmpty { "（尚無紀錄）" }
            handler.postDelayed(this, 3_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        EdgeInsets.apply(findViewById(R.id.root))

        etAccounts = findViewById(R.id.etAccounts)
        etFbAccounts = findViewById(R.id.etFbAccounts)
        etKeywords = findViewById(R.id.etKeywords)
        etExcludes = findViewById(R.id.etExcludes)
        etInterval = findViewById(R.id.etInterval)
        cbListener = findViewById(R.id.cbListener)
        cbPoll = findViewById(R.id.cbPoll)
        cbReplies = findViewById(R.id.cbReplies)
        tvPerm = findViewById(R.id.tvPerm)
        tvLog = findViewById(R.id.tvLog)

        etAccounts.setText(Prefs.accountsRaw(this))
        etFbAccounts.setText(Prefs.fbAccountsRaw(this))
        etKeywords.setText(Prefs.keywordsRaw(this))
        etExcludes.setText(Prefs.excludesRaw(this))
        etInterval.setText(Prefs.intervalSec(this).toString())
        cbListener.isChecked = Prefs.listenerEnabled(this)
        cbPoll.isChecked = Prefs.pollEnabled(this)
        cbReplies.isChecked = Prefs.pollReplies(this)

        click(R.id.btnSave) { applySettings() }
        click(R.id.btnLogin) { startActivity(Intent(this, LoginActivity::class.java)) }
        click(R.id.btnTest) {
            Toast.makeText(this, "5 秒後響鈴，現在可以先鎖定螢幕", Toast.LENGTH_LONG).show()
            handler.postDelayed({
                AlarmNotifier.fire(
                    applicationContext,
                    title = "@test 測試警報",
                    body = "這是一則測試，確認全螢幕通知與鈴聲正常。",
                    url = Web.BASE,
                    contentIntent = null,
                    dedupKey = "test:${System.currentTimeMillis()}",
                )
            }, 5_000)
        }
        click(R.id.btnClearLog) {
            Prefs.clearLog(this)
            tvLog.text = ""
        }

        click(R.id.btnPermNotif) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                openAppNotificationSettings()
            }
        }
        click(R.id.btnPermListener) { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        click(R.id.btnAppInfo) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
        }
        click(R.id.btnPermFsi) {
            if (Build.VERSION.SDK_INT >= 34) {
                open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri()))
            } else {
                Toast.makeText(this, "此 Android 版本預設已允許", Toast.LENGTH_SHORT).show()
            }
        }
        click(R.id.btnPermOverlay) {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()))
        }
        click(R.id.btnPermBattery) {
            @Suppress("BatteryLife")
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri())
            open(i)
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        handler.post(refreshLoop)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshLoop)
        saveFields()
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        refreshPermissions()
    }

    private fun saveFields() {
        Prefs.save(
            this,
            accounts = etAccounts.text.toString(),
            fbAccounts = etFbAccounts.text.toString(),
            keywords = etKeywords.text.toString(),
            excludes = etExcludes.text.toString(),
            listener = cbListener.isChecked,
            poll = cbPoll.isChecked,
            replies = cbReplies.isChecked,
            interval = etInterval.text.toString().toIntOrNull() ?: 90,
        )
    }

    private fun applySettings() {
        saveFields()
        etInterval.setText(Prefs.intervalSec(this).toString())
        val accounts = Prefs.accounts(this)
        val fbAccounts = Prefs.fbAccounts(this)
        if (accounts.isEmpty() && fbAccounts.isEmpty()) {
            Toast.makeText(this, "請先輸入要追蹤的 Threads 或 Facebook 帳號", Toast.LENGTH_SHORT).show()
            PollingService.stop(this)
            return
        }
        if (Prefs.listenerEnabled(this)) {
            if (!listenerGranted()) {
                Toast.makeText(this, "即時模式需要先開啟「通知存取權」", Toast.LENGTH_LONG).show()
            } else {
                NotificationListenerService.requestRebind(
                    ComponentName(this, ThreadsNotificationListener::class.java)
                )
            }
        }
        if (Prefs.pollEnabled(this)) {
            PollingService.stop(this)
            PollingService.start(this)
        } else {
            PollingService.stop(this)
        }
        val summary = buildList {
            if (accounts.isNotEmpty()) add("Threads " + accounts.joinToString { "@$it" })
            if (fbAccounts.isNotEmpty()) add("FB " + fbAccounts.joinToString())
        }.joinToString(" ｜ ")
        Prefs.log(this, "設定已儲存：追蹤 $summary")
        Toast.makeText(this, "已儲存並套用", Toast.LENGTH_SHORT).show()
    }

    private fun refreshPermissions() {
        val nm = getSystemService(NotificationManager::class.java)
        val notif = nm.areNotificationsEnabled()
        val fsi = if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true
        val overlay = Settings.canDrawOverlays(this)
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val threadsInstalled = packageManager.getLaunchIntentForPackage(Prefs.THREADS_PKG) != null
        val fbInstalled = Prefs.FB_PKGS.any { packageManager.getLaunchIntentForPackage(it) != null }
        fun mark(b: Boolean) = if (b) "✅" else "❌"
        tvPerm.text = buildString {
            appendLine("${mark(notif)} 本 App 可以發通知")
            appendLine("${mark(listenerGranted())} 通知存取權（即時模式必需）")
            appendLine("${mark(fsi)} 全螢幕通知")
            appendLine("${mark(overlay)} 顯示在其他應用程式上層（選用：手機使用中也盡量直接全屏）")
            appendLine("${mark(battery)} 電池不受限制（輪詢模式必需）")
            appendLine("${mark(threadsInstalled)} 已安裝 Threads App（Threads 即時模式用）")
            append("${mark(fbInstalled)} 已安裝 Facebook App（FB 即時模式用）")
        }
    }

    private fun listenerGranted(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == packageName }
    }

    private fun packageUri() = Uri.parse("package:$packageName")

    private fun openAppNotificationSettings() {
        open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
        }
    }

    private fun click(id: Int, action: () -> Unit) {
        findViewById<Button>(id).setOnClickListener { action() }
    }
}
