package com.example.ytskipper

// Compile-time switches and the only third-party apps the learner may watch.
// No messaging, banking or email apps belong here.
object Config {
    const val IG_MODE_TESTERS = "learn"
    const val WA_MODE_TESTERS = "learn"
    const val LEARN_MODE_TESTERS = "learn"

    const val TRAIN_LIMIT = 250
    const val TRAIN_MIN = 6

    val LEARN_APPS = listOf(
        "com.facebook.katana",
        "com.facebook.lite",
        "com.instagram.barcelona",
        "com.twitter.android",
        "com.snapchat.android",
        "com.reddit.frontpage",
        "com.pinterest",
        "com.linkedin.android",
        "com.zhiliaoapp.musically",
        "com.sharechat.sharechat"
    )

    fun isLearnApp(pkg: String): Boolean = pkg in LEARN_APPS

    // Banking / UPI / wallet apps often warn "accessibility service detected" and
    // ask users to disable it. The skipper simply goes idle while these are open.
    private val SENSITIVE_PKG = Regex(
        "bank|upi|paytm|phonepe|gpay|google\\.android\\.apps\\.nbu|paisa|wallet|hdfc|icici|axis|kotak|sbi|idfc|" +
            "yesbank|fampay|cred|dreamplug|jupiter|slice|navi|mobikwik|freecharge|razorpay|cashfree|" +
            "money|finance|credit|loan|invest|trading|broker|mutual|insurance|neft|imps|(?i:in\\.amazon\\.mshop)|" +
            "zerodha|groww|upstox|angelone|angelbroking|fyers|5paisa|indmoney|pay"
    )

    // App display names catch banks whose package name looks generic (e.g. "Amazon Pay", "Google Pay")
    private val SENSITIVE_LABEL = Regex(
        "\\b(bank|banking|upi|wallet|payment|payments|pay|paisa|finance|credit|debit|loan|" +
            "insurance|invest|trading|broker|mutual fund|money|card|neft|imps|savings)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isSensitive(pkg: String): Boolean =
        pkg != "com.example.ytskipper" && SENSITIVE_PKG.containsMatchIn(pkg)

    fun isSensitiveLabel(label: String?): Boolean =
        !label.isNullOrBlank() && SENSITIVE_LABEL.containsMatchIn(label)

    fun appName(pkg: String): String = when (pkg) {
        "com.facebook.katana" -> "Facebook"
        "com.facebook.lite" -> "Facebook Lite"
        "com.instagram.barcelona" -> "Threads"
        "com.twitter.android" -> "X"
        "com.snapchat.android" -> "Snapchat"
        "com.reddit.frontpage" -> "Reddit"
        "com.pinterest" -> "Pinterest"
        "com.linkedin.android" -> "LinkedIn"
        "com.zhiliaoapp.musically" -> "TikTok"
        "com.sharechat.sharechat" -> "ShareChat"
        else -> pkg
    }
}
