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
import com.google.gson.Gson

/**
 * Watches a fixed list of social/video apps, counts distinct ad-label sightings
 * ("Ad", "Sponsored", "Promoted") and their rough grid cell, then learns a
 * per-app rule. Text is compared in memory; only counters, a word and a cell
 * are stored. Training freezes after 250 reviews.
 */
object AdLearner {
    private const val TAG = "AdLearner"

    private const val SCAN_MS = 250L
    private const val POLL_MS = 250L
    private const val IDLE_STOP_MS = 8000L
    private const val MAX_NODES = 1200
    private const val MAX_SWIPES_PER_MINUTE = 8
    private const val SWIPE_PAUSE_MS = 800L
    private const val RECHECK_MS = 150L
    private const val MAX_LABEL = 40
    const val RULE_PCT = 70

    private val adLabel = Regex(
        "^\\s*(ad|advert|sponsored|promoted|anzeige|werbung|publicité|publicidad|" +
            "anuncio|patrocinado|pubblicità|sponsorizzato|reclame|gesponsord|reklama|" +
            "reklam|reklám|реклама|إعلان|sponsrad|mainos)(?:\\s*[·•|:\\-–—]\\s*.{0,30})?\\s*$",
        RegexOption.IGNORE_CASE
    )

    fun isAdLabel(label: String?): Boolean {
        val t = label?.trim() ?: return false
        return t.isNotEmpty() && t.length <= MAX_LABEL && adLabel.matches(t)
    }

    data class Rule(val word: String, val col: Int, val row: Int, val pct: Int) {
        val cell: String get() = "c${col}r$row"
        override fun toString(): String = "$word|$cell|$pct%"
    }

    data class LearnApp(
        var n: Int = 0,
        var mode: String = "learn",
        var c: MutableMap<String, Int>? = null
    )

    data class LearnData(
        var reviews: Int = 0,
        var done: Boolean = false,
        var apps: MutableMap<String, LearnApp>? = null
    )

    private class Scan(
        var ad: Boolean = false,
        var word: String? = null,
        var col: Int = 0,
        var row: Int = 0,
        var editText: Boolean = false,
        var nodes: Int = 0
    ) {
        val cell: String get() = "c${col}r$row"
    }

    private val gson = Gson()
    private val handler = Handler(Looper.getMainLooper())
    private val swipes = ArrayDeque<Long>()
    private val MODES = setOf("off", "learn", "active")

    private var cache: LearnData? = null
    private var lastScan = 0L
    private var lastEvent = 0L
    private var inAd = false
    private var reviewed = false
    private var stable = 0
    private var clear = 0
    private var busy = false
    private var polling = false
    private var curPkg = ""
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

    fun load(c: android.content.Context): LearnData {
        cache?.let { return it }
        val raw = Prefs.learnJson(c)
        val d = if (raw.isBlank()) LearnData() else try {
            gson.fromJson(raw, LearnData::class.java) ?: LearnData()
        } catch (e: Exception) {
            LearnData()
        }
        if (d.apps == null) d.apps = linkedMapOf()
        for (a in d.apps!!.values) {
            if (a.c == null) a.c = linkedMapOf()
            if (a.mode !in MODES) a.mode = "learn"
        }
        cache = d
        return d
    }

    fun invalidate() {
        cache = null
    }

    private fun persist(c: android.content.Context) {
        cache?.let { Prefs.setLearnJson(c, gson.toJson(it)) }
    }

    fun modeFor(d: LearnData, pkg: String): String {
        val m = d.apps?.get(pkg)?.mode
        return if (m == "off" || m == "learn" || m == "active") m else "learn"
    }

    fun nextMode(mode: String): String = when (mode) {
        "learn" -> "active"
        "active" -> "off"
        else -> "learn"
    }

    fun setMode(c: android.content.Context, pkg: String, mode: String) {
        val d = load(c)
        val apps = d.apps ?: linkedMapOf<String, LearnApp>().also { d.apps = it }
        apps.getOrPut(pkg) { LearnApp() }.mode = if (mode in MODES) mode else "learn"
        persist(c)
    }

    fun isLearnable(c: android.content.Context, pkg: String): Boolean {
        if (Config.isSensitive(pkg) || pkg == Prefs.DEFAULT_PKG) return false
        return Config.isLearnApp(pkg) || pkg in Prefs.apps(c)
    }

    fun allowMoreTraining(c: android.content.Context) {
        val d = load(c)
        if (d.done || d.reviews >= Config.TRAIN_LIMIT) {
            d.reviews = 0
            d.done = false
            persist(c)
        }
    }

    fun confidenceFor(app: LearnApp?): Int {
        if (app == null || app.n <= 0) return 0
        val best = app.c?.values?.maxOrNull() ?: return 0
        return best * 100 / app.n
    }

    fun ruleFor(app: LearnApp?): Rule? {
        if (app == null || app.n < Config.TRAIN_MIN) return null
        val best = app.c?.maxByOrNull { it.value } ?: return null
        val pct = best.value * 100 / app.n
        if (pct < RULE_PCT) return null
        val parts = best.key.split('|')
        if (parts.size != 2) return null
        val cell = parts[1]
        val m = Regex("c(\\d)r(\\d)").find(cell) ?: return null
        val col = m.groupValues[1].toIntOrNull() ?: return null
        val row = m.groupValues[2].toIntOrNull() ?: return null
        return Rule(parts[0], col, row, pct)
    }

    fun stopTraining(c: android.content.Context) {
        val d = load(c)
        d.done = true
        persist(c)
    }

    fun restartTraining(c: android.content.Context) {
        val d = load(c)
        d.reviews = 0
        d.done = false
        d.apps?.values?.forEach {
            it.n = 0
            it.c = linkedMapOf()
        }
        Prefs.resetLearnWould(c)
        Prefs.resetIgWaSeen(c)
        persist(c)
    }

    fun process(service: AccessibilityService) {
        lastEvent = SystemClock.elapsedRealtime()
        pollService = service
        if (!polling) {
            polling = true
            handler.post(poll)
        }
    }

    private fun tick(service: AccessibilityService) {
        if (busy) return
        if (!Prefs.enabled(service) || Prefs.isSnoozed(service)) {
            reset()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastScan < SCAN_MS) return
        lastScan = now

        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (!isLearnable(service, pkg)) {
            if (pkg != curPkg) {
                curPkg = pkg
                reset()
            }
            return
        }
        if (pkg != curPkg) {
            curPkg = pkg
            reset()
        }
        val data = load(service)
        val mode = if (BuildConfig.FLAVOR == "beta") Config.LEARN_MODE_TESTERS else modeFor(data, pkg)
        if (mode == "off") {
            reset()
            return
        }
        val r = scan(root, service)
        @Suppress("DEPRECATION") root.recycle()
        track(service, data, pkg, mode, r)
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
            if (cls.contains("EditText") || n.isEditable) out.editText = true
            val label = (n.text?.toString() ?: n.contentDescription?.toString())?.trim()
            if (!out.ad && isAdLabel(label)) {
                n.getBoundsInScreen(rect)
                out.ad = true
                out.word = adLabel.find(label ?: "")?.groupValues?.get(1)?.lowercase()
                out.col = (rect.centerX() / w * 4).toInt().coerceIn(0, 3)
                out.row = (rect.centerY() / h * 6).toInt().coerceIn(0, 5)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        out.nodes = seen
        return out
    }

    private fun track(service: AccessibilityService, d: LearnData, pkg: String, mode: String, r: Scan) {
        if (r.editText) {
            reset()
            return
        }
        if (!inAd) {
            if (r.ad) {
                inAd = true
                reviewed = false
                stable = 1
                clear = 0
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
        if (!inAd || !r.ad || reviewed || stable < 2 || clear != 0) return

        reviewed = true
        val word = r.word ?: return
        val apps = d.apps ?: linkedMapOf<String, LearnApp>().also { d.apps = it }
        val app = apps.getOrPut(pkg) { LearnApp() }
        if (app.c == null) app.c = linkedMapOf()
        val ruleBefore = ruleFor(app)

        if (!d.done && d.reviews < Config.TRAIN_LIMIT) {
            d.reviews++
            app.n++
            val key = "$word|${r.cell}"
            app.c!![key] = (app.c!![key] ?: 0) + 1
            if (d.reviews >= Config.TRAIN_LIMIT) {
                d.done = true
                Prefs.setIgMode(service, "off")
                Prefs.setWaMode(service, "off")
            }
            persist(service)
            Log.d(TAG, "review $pkg ${app.n} cell=${r.cell} reviews=${d.reviews} done=${d.done}")
        }

        val rule = ruleBefore
        if (rule != null && rule.word == word &&
            Math.abs(rule.col - r.col) <= 1 && Math.abs(rule.row - r.row) <= 1
        ) {
            if (mode == "active") {
                swipe(service, pkg, rule)
            } else if (mode == "learn" && !d.done) {
                Prefs.bumpLearnWould(service)
            }
        }
    }

    private fun swipe(service: AccessibilityService, pkg: String, rule: Rule) {
        val now = SystemClock.elapsedRealtime()
        while (swipes.isNotEmpty() && now - swipes.first() > 60_000L) swipes.removeFirst()
        if (swipes.size >= MAX_SWIPES_PER_MINUTE) return
        busy = true
        handler.postDelayed({
            val root = service.rootInActiveWindow
            val data = load(service)
            val mode = if (BuildConfig.FLAVOR == "beta") Config.LEARN_MODE_TESTERS else modeFor(data, pkg)
            if (root == null || root.packageName?.toString() != pkg || mode != "active") {
                busy = false
                return@postDelayed
            }
            val still = scan(root, service)
            @Suppress("DEPRECATION") root.recycle()
            val word = still.word
            if (!still.ad || still.editText || word == null || word != rule.word ||
                Math.abs(still.col - rule.col) > 1 || Math.abs(still.row - rule.row) > 1
            ) {
                busy = false
                return@postDelayed
            }
            val dm = service.resources.displayMetrics
            val path = Path()
            if (rule.row <= 1) {
                path.moveTo(dm.widthPixels * 0.85f, dm.heightPixels * 0.5f)
                path.lineTo(dm.widthPixels * 0.15f, dm.heightPixels * 0.5f)
            } else {
                path.moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.72f)
                path.lineTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.30f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, if (rule.row <= 1) 250 else 280))
                .build()
            swipes.addLast(now)
            val sent = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    Prefs.addCount(service)
                    Prefs.bumpAppSkip(service, pkg)
                    Prefs.recordEvent(service, "ln_ad_swipe", word, word, false, true, pkg)
                    Log.d(TAG, "swipe done $pkg ${rule}")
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
        reviewed = false
        stable = 0
        clear = 0
    }
}
