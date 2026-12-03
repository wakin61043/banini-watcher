package com.threadswatcher

/** Decides whether a Threads notification is about one of the tracked accounts. */
object Matcher {
    /**
     * Returns the account/keyword that matched, or null.
     * Usernames must match as a whole word, so "abc" does not fire for "abcd" or "x.abc".
     */
    fun match(
        haystack: String,
        accounts: List<String>,
        keywords: List<String>,
        excludes: List<String>,
    ): String? {
        if (excludes.any { haystack.contains(it, ignoreCase = true) }) return null
        for (u in accounts) {
            val re = Regex(
                "(?<![A-Za-z0-9._])" + Regex.escape(u) + "(?![A-Za-z0-9_]|\\.[A-Za-z0-9_])",
                RegexOption.IGNORE_CASE,
            )
            if (re.containsMatchIn(haystack)) return u
        }
        return keywords.firstOrNull { haystack.contains(it, ignoreCase = true) }
    }
}
