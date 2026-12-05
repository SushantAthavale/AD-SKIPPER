package com.example.ytskipper

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicLong

class SkipService : AccessibilityService() {

    private companion object {
        const val TAG = "YTSkipper"
        const val MAX_CLICKS_PER_MINUTE = 8
        const val MAX_LABEL_LENGTH = 32
        const val JITTER_MS = 120L
        const val COUNTDOWN_MAX_SECONDS = 10
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pending = false
    private val recentClicks = ArrayDeque<Long>()
    private val lastEventTime = AtomicLong(0)
    private val skipPatterns = listOf(
        Regex("^\\s*skip\\s*(ads?|ad|intro|recap|credits|opening)?\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*skip\\s+in\\s+\\d+\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*skip\\s+\\d+\\s*$", RegexOption.IGNORE_CASE),
    )
    private val baseSkipViewIds = listOf(
        "skip_ad_button",
        "skip_button",
        "ad_skip_button",
        "video_ad_skip_button",
    )

    override fun onCreate() {
        super.onCreate()
        handler.removeCallbacksAndMessages(null)
        pending = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg !in Prefs.apps(this)) return
        if (pending || !Prefs.enabled(this) || rateLimited()) return

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return

        val skipNode = findSkip(root, pkg) ?: return

        val viewId = skipNode.viewIdResourceName?.let { it.substringAfterLast("/") }
        val text = skipNode.text?.toString()
        val contentDesc = skipNode.contentDescription?.toString()
        val isCountdown = isCountdownButton(skipNode)

        val userDelay = Prefs.delay(this).toLong()
        val wait = if (isCountdown) {
            val secondsLeft = parseCountdownSeconds(skipNode) ?: COUNTDOWN_MAX_SECONDS
            val targetWait = (secondsLeft * 1000L - 1000).coerceAtLeast(500)
            targetWait + (0..JITTER_MS).random().toLong()
        } else if (isKnownSkip(skipNode, pkg)) {
            // Trained target (base or learned id): react fast, no artificial jitter
            userDelay / 4
        } else {
            userDelay + (0..JITTER_MS).random().toLong()
        }

        pending = true
        lastEventTime.set(SystemClock.elapsedRealtime())
        handler.postDelayed({
            try {
                val r = rootInActiveWindow
                val fresh = if (r != null && r.packageName?.toString() == pkg) findSkip(r, pkg) else null
                if (fresh != null && clickNode(fresh, pkg)) {
                    recentClicks.addLast(SystemClock.elapsedRealtime())
                    Prefs.addCount(this)
                    val fid = fresh.viewIdResourceName?.let { it.substringAfterLast("/") }
                    Prefs.recordEvent(
                        this, fid, fresh.text?.toString(), fresh.contentDescription?.toString(),
                        isCountdown, true, pkg
                    )
                    log("Clicked skip ($pkg, countdown=$isCountdown)")
                } else {
                    // Detected but could not click - worth reviewing/training
                    Prefs.recordEvent(this, viewId, text, contentDesc, isCountdown, false, pkg)
                }
            } finally {
                handler.postDelayed({ pending = false }, 700)
            }
        }, wait)
    }

    private fun rateLimited(): Boolean {
        val now = SystemClock.elapsedRealtime()
        while (recentClicks.isNotEmpty() && now - recentClicks.first() > 60_000) recentClicks.removeFirst()
        return recentClicks.size >= MAX_CLICKS_PER_MINUTE
    }

    private fun isKnownSkip(node: AccessibilityNodeInfo, pkg: String): Boolean {
        val id = node.viewIdResourceName?.substringAfterLast("/") ?: return false
        return id in baseSkipViewIds || id in Prefs.learnedFor(this, pkg)
    }

    private fun isCountdownButton(node: AccessibilityNodeInfo): Boolean {
        val text = (node.text ?: node.contentDescription)?.toString().orEmpty().lowercase()
        return text.matches(Regex("skip\\s+in\\s+\\d+")) || text.matches(Regex("skip\\s+\\d+"))
    }

    private fun parseCountdownSeconds(node: AccessibilityNodeInfo): Int? {
        val text = (node.text ?: node.contentDescription)?.toString().orEmpty().lowercase()
        val match = Regex("skip\\s+in\\s+(\\d+)", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("skip\\s+(\\d+)", RegexOption.IGNORE_CASE).find(text)
        return match?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun isSkipLabel(n: AccessibilityNodeInfo): Boolean {
        val t = n.text?.toString().orEmpty()
        val d = n.contentDescription?.toString().orEmpty()
        return skipPatterns.any { (t.length <= MAX_LABEL_LENGTH && it.matches(t)) ||
            (d.length <= MAX_LABEL_LENGTH && it.matches(d)) }
    }

    private fun findSkip(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        val blocked = Prefs.blockedFor(this, pkg)
        // 1. Learned + base view IDs (most reliable)
        val ids = (Prefs.learnedFor(this, pkg).toList() + baseSkipViewIds).distinct()
        for (id in ids) {
            if (id in blocked) continue
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                ?.firstOrNull { it.isVisibleToUser && it.packageName?.toString() == pkg }
                ?.let { return it }
        }
        // 2. Text / content-description based search
        for (pattern in listOf("Skip", "skip", "SKIP")) {
            root.findAccessibilityNodeInfosByText(pattern)
                ?.firstOrNull {
                    it.isVisibleToUser && !it.isPassword && it.packageName?.toString() == pkg &&
                        isSkipLabel(it) &&
                        it.viewIdResourceName?.substringAfterLast("/") !in blocked
                }
                ?.let { return it }
        }
        return null
    }

    private fun clickNode(node: AccessibilityNodeInfo, pkg: String): Boolean {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 4) {
            if (n.packageName?.toString() != pkg) return false
            if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent; hops++
        }
        return false
    }

    private fun log(msg: String) {
        if (BuildConfig.DEBUG) Log.d(TAG, msg)
    }

    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)
        pending = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pending = false
        super.onDestroy()
    }
}