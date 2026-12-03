package com.threadswatcher

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Polling mode: a foreground service that loads each tracked Threads profile (and its replies tab)
 * and each tracked public Facebook page in off-screen WebViews every N seconds and raises the alarm
 * for posts it has not seen.
 */
class PollingService : Service() {
    companion object {
        private const val NID = 1
        private const val PAGE_TIMEOUT_MS = 35_000L
        private const val RENDER_WAIT_MS = 7_000L
        private const val FB_INITIAL_WAIT_MS = 2_500L
        private const val FB_SCROLL_WAIT_MS = 2_200L
        private const val MAX_ALARMS_PER_PAGE = 3
        private const val OLD_POST_SLACK_MS = 10 * 60_000L

        fun start(c: Context) {
            c.startForegroundService(Intent(c, PollingService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, PollingService::class.java))
        }
    }

    private data class Target(val platform: String, val user: String, val tab: String) {
        val isFb get() = platform == "facebook"
        val storeKey get() = if (isFb) "fb:$user" else user
        val label get() = if (isFb) "FB文章" else if (tab.isEmpty()) "串文" else "回覆"
        val displayTag get() = if (isFb) "[FB] $user" else "@$user"
        val url get() = if (isFb) "${Web.FB_BASE}/$user" else "${Web.BASE}/@$user" + if (tab.isEmpty()) "" else "/$tab"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var fbWeb: WebView? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val queue = ArrayDeque<Target>()
    private var current: Target? = null
    private var cycleRunning = false

    private val tick = Runnable { startCycle() }
    private val extract = Runnable { doExtract() }
    private val fbScroll1 = Runnable {
        if (current?.isFb == true) {
            fbWeb?.evaluateJavascript(Web.FB_SCROLL_JS, null)
            handler.postDelayed(fbScroll2, FB_SCROLL_WAIT_MS)
        }
    }
    private val fbScroll2 = Runnable {
        if (current?.isFb == true) {
            fbWeb?.evaluateJavascript(Web.FB_SCROLL_JS, null)
            handler.postDelayed(extract, FB_SCROLL_WAIT_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AlarmNotifier.ensureChannels(this)
        val n = statusNotification("啟動中…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NID, n)
        }
        // Battery optimisation must be disabled for this to hold through Doze.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ThreadsWatcher:poll")
            .apply {
                setReferenceCounted(false)
                @Suppress("WakelockTimeout")
                acquire()
            }
        Prefs.log(this, "輪詢服務啟動")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.pollEnabled(this) || !Prefs.hasAnyAccounts(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!cycleRunning) {
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
        return START_STICKY
    }

    private fun startCycle() {
        if (!Prefs.pollEnabled(this) || !Prefs.hasAnyAccounts(this)) {
            stopSelf()
            return
        }
        queue.clear()
        for (u in Prefs.accounts(this)) {
            queue.add(Target("threads", u, ""))
            if (Prefs.pollReplies(this)) queue.add(Target("threads", u, "replies"))
        }
        for (fb in Prefs.fbAccounts(this)) {
            queue.add(Target("facebook", fb, ""))
        }
        cycleRunning = true
        next()
    }

    private fun cancelPending() {
        handler.removeCallbacks(extract)
        handler.removeCallbacks(fbScroll1)
        handler.removeCallbacks(fbScroll2)
    }

    private fun next() {
        cancelPending()
        val t = queue.removeFirstOrNull()
        if (t == null) {
            cycleRunning = false
            current = null
            web?.loadUrl("about:blank") // stop the page's own scripts between checks
            fbWeb?.loadUrl("about:blank")
            val sec = Prefs.intervalSec(this)
            updateStatus("上次檢查 ${Prefs.now()}，每 $sec 秒一次")
            handler.postDelayed(tick, sec * 1000L)
            return
        }
        current = t
        if (t.isFb) {
            // Try Meta's official Page Plugin over plain HTTP first (~300 ms, avoids /login redirects).
            Thread {
                val pluginJson = Web.fetchFacebookPluginJson(t.user)
                handler.post {
                    if (current !== t) return@post
                    if (pluginJson != null) {
                        current = null
                        try {
                            handleJson(t, pluginJson)
                        } catch (e: Exception) {
                            Prefs.log(this, "${t.displayTag} ${t.label}：解析失敗 ${e.message}")
                        }
                        handler.postDelayed({ next() }, 500)
                    } else {
                        // Fallback to off-screen desktop WebView for public profiles not exposed via Page Plugin.
                        handler.postDelayed(extract, PAGE_TIMEOUT_MS)
                        fbWebView().loadUrl(t.url)
                    }
                }
            }.start()
        } else {
            handler.postDelayed(extract, PAGE_TIMEOUT_MS)
            webView().loadUrl(t.url)
        }
    }

    private fun webView(): WebView = web ?: WebView(this).also { w ->
        Web.configure(w)
        // Give the off-screen page a phone-sized viewport so the feed actually renders.
        w.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        w.layout(0, 0, 1080, 2400)
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (current?.isFb == false && url != null && url.startsWith(Web.BASE)) {
                    handler.removeCallbacks(extract)
                    handler.postDelayed(extract, RENDER_WAIT_MS)
                }
            }
        }
        web = w
    }

    private fun fbWebView(): WebView = fbWeb ?: WebView(this).also { w ->
        Web.configureDesktop(w)
        // Desktop viewport so public Facebook pages render desktop Relay JSON + feed articles.
        w.measure(
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        w.layout(0, 0, 1280, 2400)
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (current?.isFb == true && url != null && url.startsWith(Web.FB_BASE)) {
                    view?.evaluateJavascript(Web.FB_HOOK_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (current?.isFb == true && url != null && url.startsWith(Web.FB_BASE)) {
                    view?.evaluateJavascript(Web.FB_HOOK_JS, null)
                    handler.removeCallbacks(fbScroll1)
                    handler.removeCallbacks(fbScroll2)
                    handler.postDelayed(fbScroll1, FB_INITIAL_WAIT_MS)
                }
            }
        }
        fbWeb = w
    }

    private fun doExtract() {
        cancelPending()
        val t = current ?: return
        current = null
        val w = (if (t.isFb) fbWeb else web) ?: return
        val script = if (t.isFb) Web.FB_EXTRACT_JS else Web.EXTRACT_JS.replace("__USER__", t.user)
        w.evaluateJavascript(script) { raw ->
            try {
                handleResult(t, raw)
            } catch (e: Exception) {
                Prefs.log(this, "${t.displayTag} ${t.label}：解析失敗 ${e.message}")
            }
            handler.postDelayed({ next() }, 1_500)
        }
    }

    private fun handleResult(t: Target, raw: String?) {
        val json = JSONTokener(raw ?: "null").nextValue() as? String
        if (json == null) {
            Prefs.log(this, "${t.displayTag} ${t.label}：頁面沒有回應")
            return
        }
        handleJson(t, json)
    }

    private fun handleJson(t: Target, json: String) {
        val o = JSONObject(json)
        val arr = o.getJSONArray("items")
        val pageName = o.optString("pageName", "")
        data class Item(val code: String, val ts: Long, val text: String, val url: String, val author: String)
        val items = (0 until arr.length()).map {
            val j = arr.getJSONObject(it)
            Item(
                code = j.getString("code"),
                ts = j.optLong("ts", 0L),
                text = j.optString("text"),
                url = j.optString("url"),
                author = j.optString("author"),
            )
        }
        if (items.isEmpty()) {
            if (t.isFb) {
                if (!o.optBoolean("login") && pageName.isNotBlank()) {
                    if (!Prefs.isSeeded(this, t.storeKey, t.tab)) {
                        Prefs.setSeeded(this, t.storeKey, t.tab)
                        Prefs.log(this, "[FB] $pageName：初始化完成（目前沒有公開文章）")
                    }
                    return
                }
                val why = if (o.optBoolean("login")) "被要求登入或帳號未公開" else "粉專不存在、未公開或網頁改版"
                Prefs.log(this, "${t.displayTag}：沒抓到任何文章（$why）")
                return
            }
            val why = if (o.optBoolean("login")) "需要登入，請按「登入 Threads」" else "可能需要登入或網頁改版"
            Prefs.log(this, "@${t.user} ${t.label}：沒抓到任何內容（$why）")
            return
        }

        val seen = Prefs.seen(this, t.storeKey)
        val newestBefore = Prefs.newestTs(this, t.storeKey)
        items.maxOf { it.ts }.let { Prefs.setNewestTs(this, t.storeKey, it) }

        val labelName = if (t.isFb) "[FB] ${pageName.ifBlank { t.user }}" else "@${t.user} ${t.label}"
        if (!Prefs.isSeeded(this, t.storeKey, t.tab)) {
            seen.addAll(items.map { it.code })
            Prefs.saveSeen(this, t.storeKey, seen)
            Prefs.setSeeded(this, t.storeKey, t.tab)
            Prefs.log(this, "$labelName：初始化完成，記下 ${items.size} 則現有內容，之後的新內容才會響")
            return
        }

        val fresh = items.filter { it.code !in seen }
        if (fresh.isEmpty()) return
        seen.addAll(fresh.map { it.code })
        Prefs.saveSeen(this, t.storeKey, seen)

        // Older posts can appear when the page happens to render more of the feed; skip those.
        val alarming = fresh.filter { it.ts == 0L || it.ts > newestBefore - OLD_POST_SLACK_MS }
        if (alarming.size < fresh.size) {
            Prefs.log(this, "$labelName：略過 ${fresh.size - alarming.size} 則較舊的內容")
        }
        for (item in alarming.sortedBy { it.ts }.take(MAX_ALARMS_PER_PAGE)) {
            val alarmTitle = if (t.isFb) {
                "[FB] ${item.author.ifBlank { pageName.ifBlank { t.user } }} 有新文章"
            } else {
                "@${t.user} 有新${t.label}"
            }
            val postUrl = if (t.isFb) {
                item.url.ifBlank { "${Web.FB_BASE}/${item.code}" }
            } else {
                "${Web.BASE}/@${t.user}/post/${item.code}"
            }
            val dedup = if (t.isFb) "fb:${item.code}" else "p:${item.code}"
            AlarmNotifier.fire(
                this,
                title = alarmTitle,
                body = item.text.ifBlank { "（點「打開貼文」查看）" },
                url = postUrl,
                contentIntent = null,
                dedupKey = dedup,
            )
        }
    }

    private fun statusNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val parts = buildList {
            val th = Prefs.accounts(this@PollingService)
            val fb = Prefs.fbAccounts(this@PollingService)
            if (th.isNotEmpty()) add(th.joinToString { "@$it" })
            if (fb.isNotEmpty()) add("FB: " + fb.joinToString())
        }
        return Notification.Builder(this, AlarmNotifier.CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("追蹤中：" + parts.joinToString(" ｜ ").ifEmpty { "無" })
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateStatus(text: String) {
        getSystemService(NotificationManager::class.java).notify(NID, statusNotification(text))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        fbWeb?.destroy()
        fbWeb = null
        wakeLock?.release()
        Prefs.log(this, "輪詢服務停止")
        super.onDestroy()
    }
}
