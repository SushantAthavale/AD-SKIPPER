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
 * WhatsApp Status ads show a small "Ad" label at the top left (it may read
 * "Ad · Keep watching"). Learn mode only counts them; active mode swipes left
 * once. Chats and replies are blocked by a visible text box. We never tap.
 */
object WaAds {
    val PKGS = setOf("com.whatsapp", "com.whatsapp.w4b")
    private const val TAG = "WaAds"

    private const val SCAN_MS = 250L
    private const val POLL_MS = 250L
    private const val IDLE_STOP_MS = 8000L
    private const val MAX_NODES = 800
    private const val MAX_SWIPES_PER_MINUTE = 8
    private const val SWIPE_PAUSE_MS = 800L
    private const val RECHECK_MS = 150L
    private const val PARTIAL_COOLDOWN_MS = 5000L
    private const val MAX_LABEL = 24

    private const val HEADER_Y = 0.25f
    private const val HEADER_X = 0.75f

    // Latest rules (v1.8): only "Ad", optionally followed by a separator and a short tail.
    private val adLabel = Regex(
        "^\\s*ad(?:\\s*[·•|:\\-–—]\\s*.{0,30})?\\s*$",
        RegexOption.IGNORE_CASE
    )
    // Debug only: names worth showing next to the Ad label. Ordinary text stays hidden.
    private val debugButton = Regex(
        "^\\s*(send message|shop now|learn more|keep watching|visit|install now|sign up|buy now|order now|download|subscribe|apply now|book now|get offer)\\b.*$",
        RegexOption.IGNORE_CASE
    )
    private val adPrefix = Regex("^\\s*ad\\s*[·•|:\\-–—]?\\s*", RegexOption.IGNORE_CASE)

    private val handler = Handler(Looper.getMainLooper())
    private val swipes = ArrayDeque<Long>()

    private var lastScan = 0L
    private var lastEvent = 0L
    private var lastPartial = 0L
    private var inAd = false
    private var acted = false
    private var stable = 0
    private var clear = 0
    private var busy = false
    private var polling = false
    private var pollService: AccessibilityService? = null

    private var debugUntil = 0L
    private var debugDone = false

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

    private val MODES = setOf("off", "learn", "active")

    fun effectiveMode(c: android.content.Context): String {
        if (BuildConfig.FLAVOR == "beta") return Config.WA_MODE_TESTERS
        val m = Prefs.waMode(c)
        return if (m in MODES) m else "learn"
    }

    fun process(service: AccessibilityService) {
        lastEvent = SystemClock.elapsedRealtime()
        pollService = service
        if (!polling) {
            polling = true
            handler.post(poll)
        }
    }

    fun startDebug(c: android.content.Context) {
        debugUntil = SystemClock.elapsedRealtime() + 8000L
        debugDone = false
        Prefs.setWaDump(c, "Scanning for an Ad label…")
    }

    private class Scan(
        var ad: Boolean = false,
        var stray: Boolean = false,
        var editText: Boolean = false,
        var nodes: Int = 0,
        var label: String? = null,
        var cell: String? = null,
        var at: String? = null,
        var buttons: MutableList<String> = mutableListOf()
    )

    private fun tick(service: AccessibilityService) {
        if (busy) return
        if (!Prefs.enabled(service) || Prefs.isSnoozed(service)) {
            reset()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val capture = debugUntil > 0 && now <= debugUntil && !debugDone
        val mode = effectiveMode(service)
        if (mode == "off" && !capture) return
        if (now - lastScan < SCAN_MS) return
        lastScan = now
        if (debugUntil > 0 && now > debugUntil && !debugDone) {
            debugDone = true
            Prefs.setWaDump(service, "No Ad label seen during the scan.")
        }

        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (pkg !in PKGS) return
        val r = scan(root, service, capture)
        @Suppress("DEPRECATION") root.recycle()
        if (mode != "off") track(service, pkg, mode, r)
        if (capture && !debugDone && (r.ad || r.stray)) {
            debugDone = true
            Prefs.setWaDump(service, dump(r, mode))
        }
    }

    private fun scan(root: AccessibilityNodeInfo, service: AccessibilityService, capture: Boolean): Scan {
        val out = Scan()
        val dm = service.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        val rect = Rect()
        stack.add(root)
        var seen = 0
        var debugRows = 0
        while (stack.isNotEmpty() && seen < MAX_NODES) {
            val n = stack.removeFirst()
            seen++
            if (!n.isVisibleToUser) continue
            val cls = n.className?.toString() ?: ""
            if (cls.contains("EditText") || n.isEditable) out.editText = true
            val label = (n.text?.toString() ?: n.contentDescription?.toString())?.trim()
            if (!label.isNullOrEmpty() && label.length <= MAX_LABEL) {
                if (adLabel.matches(label)) {
                    n.getBoundsInScreen(rect)
                    val inHeader = rect.centerY() < HEADER_Y * h && rect.centerX() < HEADER_X * w
                    if (inHeader) {
                        out.ad = true
                        if (out.label == null) {
                            out.label = safeAdLabel(label)
                            out.cell = cell(rect.centerX() / w, rect.centerY() / h)
                            out.at = "x=${"%.2f".format(rect.centerX() / w)} y=${"%.2f".format(rect.centerY() / h)}"
                        }
                    } else {
                        out.stray = true
                    }
                }
            }
            if (capture && debugRows < 24 && !label.isNullOrEmpty()) {
                if (adLabel.matches(label)) {
                    n.getBoundsInScreen(rect)
                    val at = "x=${"%.2f".format(rect.centerX() / w)} y=${"%.2f".format(rect.centerY() / h)}"
                    out.buttons.add("«${safeAdLabel(label)}» $at")
                    debugRows++
                } else if (debugButton.matches(label)) {
                    n.getBoundsInScreen(rect)
                    val at = "x=${"%.2f".format(rect.centerX() / w)} y=${"%.2f".format(rect.centerY() / h)}"
                    out.buttons.add("«${label.take(40)}» $at")
                    debugRows++
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        out.nodes = seen
        return out
    }

    private fun track(service: AccessibilityService, pkg: String, mode: String, r: Scan) {
        if (r.editText) {
            reset()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (r.stray && now - lastPartial >= PARTIAL_COOLDOWN_MS) {
            lastPartial = now
            Prefs.bumpWaPartial(service)
        }

        if (!inAd) {
            if (r.ad) {
                inAd = true
                acted = false
                stable = 1
                clear = 0
                Prefs.bumpWaSeen(service)
                Log.d(TAG, "ad seen (seen=${Prefs.waSeen(service)}) mode=$mode cell=${r.cell}")
            }
            return
        }

        if (r.ad) {
            stable++
            clear = 0
        } else {
            clear++
            if (clear >= 3) {
                reset()
                return
            }
        }
        if (inAd && r.ad && !acted && stable >= 2 && clear == 0) {
            acted = true
            if (mode == "active") swipe(service, pkg) else Prefs.bumpWaWould(service)
        }
    }

    private fun swipe(service: AccessibilityService, pkg: String) {
        val now = SystemClock.elapsedRealtime()
        while (swipes.isNotEmpty() && now - swipes.first() > 60_000L) swipes.removeFirst()
        if (swipes.size >= MAX_SWIPES_PER_MINUTE) return
        busy = true
        handler.postDelayed({
            val root = service.rootInActiveWindow
            if (root == null || root.packageName?.toString() != pkg || effectiveMode(service) != "active") {
                busy = false
                return@postDelayed
            }
            val still = scan(root, service, false)
            @Suppress("DEPRECATION") root.recycle()
            if (!still.ad || still.editText) {
                busy = false
                return@postDelayed
            }
            val dm = service.resources.displayMetrics
            val path = Path().apply {
                moveTo(dm.widthPixels * 0.85f, dm.heightPixels * 0.5f)
                lineTo(dm.widthPixels * 0.15f, dm.heightPixels * 0.5f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 250))
                .build()
            swipes.addLast(now)
            val sent = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    Prefs.bumpWaSwiped(service)
                    Prefs.addCount(service)
                    Prefs.bumpAppSkip(service, pkg)
                    Prefs.recordEvent(service, "wa_ad_swipe", "Ad", "Ad", false, true, pkg)
                    Log.d(TAG, "swipe done swiped=${Prefs.waSwiped(service)} count=${Prefs.count(service)}")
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
        reset()
        lastScan = SystemClock.elapsedRealtime() + SWIPE_PAUSE_MS
    }

    private fun reset() {
        inAd = false
        acted = false
        stable = 0
        clear = 0
    }

    private fun cell(x: Float, y: Float): String {
        val col = (x * 4).toInt().coerceIn(0, 3)
        val row = (y * 6).toInt().coerceIn(0, 5)
        return "c${col}r$row"
    }

    // Keep the "Ad" label and a known ad CTA; hide any other tail.
    private fun safeAdLabel(label: String): String {
        val tail = label.replaceFirst(adPrefix, "").trim()
        if (tail.isBlank()) return "Ad"
        return if (debugButton.matches(tail)) "Ad · $tail" else "Ad"
    }

    private fun dump(r: Scan, mode: String): String = buildString {
        append("WHATSAPP SCAN\n")
        append("RESULT ad_label=").append(r.label ?: "-")
        append(" cell=").append(r.cell ?: "-")
        append(" ").append(r.at ?: "")
        append(" text_box=").append(r.editText)
        append(" nodes=").append(r.nodes)
        append(" mode=").append(mode).append('\n')
        append("result=").append(if (r.ad) "ad" else "maybe").append('\n')
        append("labels:\n")
        for (line in r.buttons) append(line).append('\n')
    }
}
