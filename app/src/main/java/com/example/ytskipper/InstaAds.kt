package com.example.ytskipper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Instagram Reels ads show a small "Ad" label on the right side and have no Skip
 * button. In learn mode we only count them; in active mode we swipe up once.
 * We never tap anything on Instagram.
 */
object InstaAds {
    const val PKG = "com.instagram.android"
    private const val TAG = "InstaAds"

    private const val SCAN_MS = 400L
    private const val POLL_MS = 450L
    private const val IDLE_STOP_MS = 8000L
    private const val MAX_NODES = 2500
    private const val MAX_SWIPES_PER_MINUTE = 8
    private const val SWIPE_PAUSE_MS = 1200L
    private const val RECHECK_MS = 600L
    private const val PARTIAL_COOLDOWN_MS = 5000L
    private const val MAX_LABEL = 24

    private const val RIGHT_X = 0.80f
    private const val BOTTOM_Y = 0.75f

    private val adLabel = Regex(
        "^\\s*(ad|annonce|anuncio|anzeige|pubblicità|publicidad|advertisement|sponsored|реклама|广告)\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val ctaLabel = Regex(
        "^\\s*(learn more|shop now|install now|sign up|download|get offer|book now|apply now|contact us|subscribe|order now)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val handler = Handler(Looper.getMainLooper())
    private val swipes = ArrayDeque<Long>()

    private var lastScan = 0L
    private var lastEvent = 0L
    private var lastDebug = 0L
    private var lastPartial = 0L
    private var inAd = false
    private var acted = false
    private var niCounted = false
    private var stable = 0
    private var clear = 0
    private var busy = false
    private var polling = false
    private var pollService: AccessibilityService? = null

    private val poll = object : Runnable {
        override fun run() {
            val s = pollService ?: return
            if (SystemClock.elapsedRealtime() - lastEvent > IDLE_STOP_MS) {
                pollService = null
                polling = false
                return
            }
            tick(s)
            handler.postDelayed(this, POLL_MS)
        }
    }

    fun effectiveMode(c: android.content.Context): String {
        if (BuildConfig.FLAVOR == "beta") return "learn"
        val m = Prefs.igMode(c)
        return if (m in MODES) m else "learn"
    }

    private val MODES = setOf("off", "learn", "active")

    private class Scan(
        var ad: Boolean = false,
        var stray: Boolean = false,
        var cta: Boolean = false,
        var ni: Boolean = false,
        var editText: Boolean = false,
        var nodes: Int = 0
    )

    fun process(service: AccessibilityService) {
        lastEvent = SystemClock.elapsedRealtime()
        pollService = service
        if (!polling) {
            polling = true
            handler.post(poll)
        }
    }

    private fun tick(service: AccessibilityService) {
        val mode = effectiveMode(service)
        if (mode == "off" || busy) return
        if (!Prefs.enabled(service) || Prefs.isSnoozed(service)) {
            inAd = false
            acted = false
            stable = 0
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastScan < SCAN_MS) return
        lastScan = now

        val root = service.rootInActiveWindow ?: return
        if (root.packageName?.toString() != PKG) return
        val r = scan(root, service)
        @Suppress("DEPRECATION") root.recycle()
        track(service, mode, r)
        if (now - lastDebug > 5000) {
            lastDebug = now
            Log.d(TAG, "scan nodes=${r.nodes} ad=${r.ad} stray=${r.stray} cta=${r.cta} ni=${r.ni} edit=${r.editText} mode=$mode inAd=$inAd")
        }
    }

    private fun scan(root: AccessibilityNodeInfo, service: AccessibilityService): Scan {
        val out = Scan()
        val dm = service.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        val rect = Rect()
        stack.add(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < MAX_NODES) {
            val n = stack.removeFirst()
            seen++
            if (!n.isVisibleToUser) continue
            val cls = n.className?.toString() ?: ""
            if (cls.contains("EditText")) out.editText = true
            val label = (n.text?.toString() ?: n.contentDescription?.toString())?.trim()
            if (!label.isNullOrEmpty() && label.length <= MAX_LABEL) {
                if (adLabel.matches(label)) {
                    n.getBoundsInScreen(rect)
                    val rightSide = rect.centerX() > RIGHT_X * w && rect.centerY() > BOTTOM_Y * h
                    if (rightSide) {
                        out.ad = true
                    } else {
                        out.stray = true
                        Log.d(TAG, "ad label '${label}' rejected at ${"%.2f".format(rect.centerX() / w)},${"%.2f".format(rect.centerY() / h)} nodes=$seen")
                    }
                } else if (label.equals("sponsored", true)) {
                    out.stray = true
                } else if (ctaLabel.matches(label)) {
                    out.cta = true
                } else if (label.equals("not interested", true)) {
                    out.ni = true
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        out.nodes = seen
        return out
    }

    private fun track(service: AccessibilityService, mode: String, r: Scan) {
        val ad = r.ad && !r.editText
        if (r.stray || (r.cta && !ad)) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastPartial >= PARTIAL_COOLDOWN_MS) {
                lastPartial = now
                Prefs.bumpIgPartial(service)
            }
        }

        if (!inAd) {
            if (ad) {
                inAd = true
                acted = false
                niCounted = false
                stable = 1
                clear = 0
                Prefs.bumpIgSeen(service)
                Log.d(TAG, "ad seen (seen=${Prefs.igSeen(service)}) mode=$mode")
            }
            return
        }

        if (ad) {
            stable++
            clear = 0
        } else {
            clear++
            if (clear >= 3) {
                inAd = false
                acted = false
                stable = 0
                clear = 0
            }
        }
        if (inAd && r.ni && !niCounted) {
            niCounted = true
            Prefs.bumpIgActionable(service)
        }
        if (inAd && ad && !acted && stable >= 2 && clear == 0) {
            acted = true
            if (mode == "active") swipe(service) else Prefs.bumpIgWould(service)
        }
    }

    private fun swipe(service: AccessibilityService) {
        val now = SystemClock.elapsedRealtime()
        while (swipes.isNotEmpty() && now - swipes.first() > 60_000L) swipes.removeFirst()
        if (swipes.size >= MAX_SWIPES_PER_MINUTE) return
        busy = true
        handler.postDelayed({
            val root = service.rootInActiveWindow
            if (root == null || root.packageName?.toString() != PKG || effectiveMode(service) != "active") {
                busy = false
                return@postDelayed
            }
            val stillAd = scan(root, service).ad
            @Suppress("DEPRECATION") root.recycle()
            if (!stillAd) {
                busy = false
                return@postDelayed
            }
            val dm = service.resources.displayMetrics
            val path = Path().apply {
                moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.62f)
                lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.28f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 280))
                .build()
            swipes.addLast(now)
            val sent = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    Prefs.bumpIgTapped(service)
                    Prefs.addCount(service)
                    Prefs.bumpAppSkip(service, PKG)
                    Prefs.recordEvent(service, "ig_ad_swipe", "Ad", "Ad", false, true, PKG)
                    Log.d(TAG, "swipe done tapped=${Prefs.igTapped(service)} count=${Prefs.count(service)} samples=${Prefs.eventCount(service)}")
                    finishSwipe()
                }
                override fun onCancelled(g: GestureDescription?) = finishSwipe()
            }, null)
            if (!sent) {
                swipes.removeLast()
                busy = false
            }
        }, RECHECK_MS)
    }

    private fun finishSwipe() {
        busy = false
        // Fresh state so the next (even back-to-back) ad is counted again
        inAd = false
        acted = false
        stable = 0
        clear = 0
        niCounted = false
        lastScan = SystemClock.elapsedRealtime() + SWIPE_PAUSE_MS
    }
}
