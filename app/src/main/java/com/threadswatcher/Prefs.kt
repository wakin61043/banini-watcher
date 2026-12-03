package com.threadswatcher

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** All settings, the "already seen" post store and the on-screen log. */
object Prefs {
    const val THREADS_PKG = "com.instagram.barcelona"
    val FB_PKGS = setOf("com.facebook.katana", "com.facebook.lite")

    private const val K_ACCOUNTS = "accounts"
    private const val K_FB_ACCOUNTS = "fb_accounts"
    private const val K_KEYWORDS = "keywords"
    private const val K_EXCLUDES = "excludes"
    private const val K_LISTENER = "listener_enabled"
    private const val K_POLL = "poll_enabled"
    private const val K_REPLIES = "poll_replies"
    private const val K_INTERVAL = "interval_sec"
    private const val K_LOG = "log"

    private val USERNAME = Regex("[a-z0-9._]+")
    private val FB_HANDLE = Regex("[a-z0-9._-]{1,80}")
    private val DIGITS_ID = Regex("\\d{6,30}")
    private val PROFILE_PHP_RE = Regex("^/?profile\\.php\\?.*\\bid=(\\d{5,30})\\b", RegexOption.IGNORE_CASE)
    private val FB_P_RE = Regex("^/?p/[^/?#\\s]+$", RegexOption.IGNORE_CASE)
    private val FB_PEOPLE_RE = Regex("^/?people/[^/?#\\s]+/\\d{5,30}$", RegexOption.IGNORE_CASE)
    private val FB_HOST_RE = Regex("(^|\\.)(facebook|fb)\\.com$", RegexOption.IGNORE_CASE)
    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("threads_watcher", Context.MODE_PRIVATE)

    private fun lines(raw: String?): List<String> =
        raw.orEmpty().split('\n', ',', '，').map { it.trim() }.filter { it.isNotEmpty() }

    // ---- settings ----

    /** Normalised Threads usernames (lowercase, no @, only legal username characters). */
    fun accounts(c: Context): List<String> =
        lines(accountsRaw(c)).map { it.removePrefix("@").lowercase() }
            .filter { USERNAME.matches(it) }.distinct()

    /** Normalised public Facebook pages/profiles (username, profile.php?id=..., p/..., people/...). */
    fun fbAccounts(c: Context): List<String> =
        lines(fbAccountsRaw(c)).mapNotNull { normalizeFbAccount(it) }.distinct()

    fun hasAnyAccounts(c: Context): Boolean = accounts(c).isNotEmpty() || fbAccounts(c).isNotEmpty()

    fun normalizeFbAccount(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("http://", true) || s.startsWith("https://", true) ||
            Regex("^(?:www\\.|m\\.|mbasic\\.|web\\.)?(?:facebook|fb)\\.com/", RegexOption.IGNORE_CASE).containsMatchIn(s)
        ) {
            val uri = Uri.parse(if (s.startsWith("http", true)) s else "https://$s")
            val host = uri.host ?: return null
            if (!FB_HOST_RE.containsMatchIn(host)) return null
            val path = (uri.path ?: "").trim('/')
            if (path.equals("profile.php", true)) {
                val id = uri.getQueryParameter("id")?.trim().orEmpty()
                return if (Regex("^\\d{5,30}$").matches(id)) "profile.php?id=$id" else null
            }
            val parts = path.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            if (parts[0].equals("p", true) && parts.size >= 2) {
                return "p/${parts[1]}"
            }
            if (parts[0].equals("people", true) && parts.size >= 3 && Regex("^\\d{5,30}$").matches(parts[2])) {
                return "people/${parts[1]}/${parts[2]}"
            }
            s = if (parts[0].equals("pg", true) && parts.size >= 2) parts[1] else parts[0]
        }
        PROFILE_PHP_RE.find(s)?.let { return "profile.php?id=${it.groupValues[1]}" }
        if (FB_P_RE.matches(s)) return s.trimStart('/')
        if (FB_PEOPLE_RE.matches(s)) return s.trimStart('/')
        s = s.trimStart('@', '/').trimEnd('/')
        if (DIGITS_ID.matches(s)) return "profile.php?id=$s"
        val lower = s.lowercase()
        return if (FB_HANDLE.matches(lower)) lower else null
    }

    fun accountsRaw(c: Context): String = sp(c).getString(K_ACCOUNTS, "")!!
    fun fbAccountsRaw(c: Context): String = sp(c).getString(K_FB_ACCOUNTS, "")!!
    fun keywordsRaw(c: Context): String = sp(c).getString(K_KEYWORDS, "")!!
    fun excludesRaw(c: Context): String = sp(c).getString(K_EXCLUDES, "")!!
    fun keywords(c: Context): List<String> = lines(keywordsRaw(c))
    fun excludes(c: Context): List<String> = lines(excludesRaw(c))

    fun listenerEnabled(c: Context): Boolean = sp(c).getBoolean(K_LISTENER, true)
    fun pollEnabled(c: Context): Boolean = sp(c).getBoolean(K_POLL, false)
    fun pollReplies(c: Context): Boolean = sp(c).getBoolean(K_REPLIES, true)
    fun intervalSec(c: Context): Int = sp(c).getInt(K_INTERVAL, 90).coerceAtLeast(30)

    fun save(
        c: Context, accounts: String, fbAccounts: String, keywords: String, excludes: String,
        listener: Boolean, poll: Boolean, replies: Boolean, interval: Int,
    ) {
        sp(c).edit()
            .putString(K_ACCOUNTS, accounts)
            .putString(K_FB_ACCOUNTS, fbAccounts)
            .putString(K_KEYWORDS, keywords)
            .putString(K_EXCLUDES, excludes)
            .putBoolean(K_LISTENER, listener)
            .putBoolean(K_POLL, poll)
            .putBoolean(K_REPLIES, replies)
            .putInt(K_INTERVAL, interval.coerceAtLeast(30))
            .apply()
    }

    // ---- seen posts (polling mode), shared by the posts and replies tabs of one user ----

    @Synchronized
    fun seen(c: Context, user: String): LinkedHashSet<String> =
        LinkedHashSet(sp(c).getString("seen_$user", "")!!.split('\n').filter { it.isNotEmpty() })

    @Synchronized
    fun saveSeen(c: Context, user: String, set: Collection<String>) {
        sp(c).edit().putString("seen_$user", set.toList().takeLast(600).joinToString("\n")).apply()
    }

    fun isSeeded(c: Context, user: String, tab: String): Boolean =
        sp(c).getBoolean("seeded_${user}_$tab", false)

    fun setSeeded(c: Context, user: String, tab: String) {
        sp(c).edit().putBoolean("seeded_${user}_$tab", true).apply()
    }

    /** Newest post time (epoch ms) seen for a user; used to ignore old posts that scroll into view. */
    fun newestTs(c: Context, user: String): Long = sp(c).getLong("newest_$user", 0L)

    fun setNewestTs(c: Context, user: String, ts: Long) {
        if (ts > newestTs(c, user)) sp(c).edit().putLong("newest_$user", ts).apply()
    }

    // ---- log ----

    @Synchronized
    fun log(c: Context, msg: String) {
        val line = "${timeFmt.format(Date())}  ${msg.replace('\n', ' ').take(300)}"
        val old = sp(c).getString(K_LOG, "")!!
        val joined = (sequenceOf(line) + old.lineSequence().filter { it.isNotEmpty() })
            .take(200).joinToString("\n")
        sp(c).edit().putString(K_LOG, joined).apply()
    }

    fun logText(c: Context): String = sp(c).getString(K_LOG, "")!!

    @Synchronized
    fun clearLog(c: Context) {
        sp(c).edit().remove(K_LOG).apply()
    }

    @Synchronized
    fun now(): String = timeFmt.format(Date())
}
