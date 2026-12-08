package com.example.ytskipper

import android.animation.ValueAnimator
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val isBeta = BuildConfig.FLAVOR == "beta"
    private var codeGate: View? = null
    private lateinit var count: TextView
    private lateinit var hourlyChart: SkipChartView
    private lateinit var milestoneTimeline: LinearLayout
    private lateinit var cycleLabel: TextView
    private var congratsOverlay: View? = null
    private var allowCongrats = false
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var lockSwitch: MaterialSwitch
    private lateinit var delaySlider: Slider
    private lateinit var delayValue: TextView
    private var built = false
    private var shownCount = 0
    private var countAnimator: ValueAnimator? = null
    private var authAt = 0L
    private var authInProgress = false
    private val AUTH_WINDOW_MS = 60_000L
    private val dateFormat = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Prefs.setNotifAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        ensureAuth()
    }

    override fun onResume() {
        super.onResume()
        if (built) { ensureAuth(); refresh(); populatePermissions(); populateTrain(); if (allowCongrats) showPendingCongrats() }
    }

    private fun ensureAuth() {
        if (authInProgress) return
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val needs = Prefs.lock(this) && km.isDeviceSecure
        val fresh = built && SystemClock.elapsedRealtime() - authAt < AUTH_WINDOW_MS
        if (!needs || fresh) { if (!built) buildUi(); return }

        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("Unlock AD SKIPPER", "Confirm it's you to change settings")
        if (i == null) { if (!built) buildUi(); return }
        authInProgress = true
        @Suppress("DEPRECATION")
        startActivityForResult(i, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(req, res, data)
        authInProgress = false
        if (req == 1) {
            if (res == RESULT_OK) { authAt = SystemClock.elapsedRealtime(); if (!built) buildUi() }
            else finish()
        }
    }

    private fun buildUi() {
        built = true
        setContentView(R.layout.activity_main)
        // Logo splash on first launch, after an update, and on the first open of each day
        val firstRun = !Prefs.onboarded(this)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val showIntro = firstRun ||
            Prefs.splashVersion(this) != BuildConfig.VERSION_NAME ||
            Prefs.splashDay(this) != today
        if (showIntro) {
            Prefs.setSplashVersion(this, BuildConfig.VERSION_NAME)
            Prefs.setSplashDay(this, today)
            showSplash()
        }


        count = findViewById(R.id.count)
        hourlyChart = findViewById(R.id.hourlyChart)
        milestoneTimeline = findViewById(R.id.milestoneTimeline)
        cycleLabel = findViewById(R.id.cycleLabel)
        enabledSwitch = findViewById(R.id.enabledSwitch)
        lockSwitch = findViewById(R.id.lockSwitch)
        delaySlider = findViewById(R.id.delaySlider)
        delayValue = findViewById(R.id.delayValue)

        enabledSwitch.isChecked = Prefs.enabled(this)
        enabledSwitch.setOnCheckedChangeListener { _, v -> Prefs.setEnabled(this, v) }

        lockSwitch.isChecked = Prefs.lock(this)
        lockSwitch.setOnCheckedChangeListener { _, v -> Prefs.setLock(this, v) }

        val d = (Prefs.delay(this) / 50 * 50).coerceIn(0, 2000)
        delaySlider.addOnChangeListener { _, value, fromUser ->
            val ms = value.toInt()
            delayValue.text = "$ms ms"
            if (fromUser) Prefs.setDelay(this, ms)
        }
        delaySlider.post {
            delaySlider.value = d.toFloat()
            delayValue.text = "$d ms"
        }

        updateGreeting()

        findViewById<MaterialButton>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<MaterialButton>(R.id.btnTrain).setOnClickListener { showTrainingDialog() }
        findViewById<MaterialButton>(R.id.btnAddPhrase).setOnClickListener { showAddPhraseDialog() }
        findViewById<MaterialButton>(R.id.btnReset).setOnClickListener {
            Prefs.resetCount(this); refresh()
        }

        val versionText = findViewById<TextView>(R.id.versionText)
        versionText.text = try {
            "v${packageManager.getPackageInfo(packageName, 0).versionName}"
        } catch (e: Exception) { "v?" }

        findViewById<MaterialButton>(R.id.btnUpdate).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.update_url))))
            } catch (e: Exception) {
                Toast.makeText(this, "No app to open the download page", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<MaterialButton>(R.id.btnAddApp).setOnClickListener { showAddAppDialog() }

        findViewById<BottomNavigationView>(R.id.bottomNav).setOnNavigationItemSelectedListener { item ->
            showPage(item.itemId)
            true
        }
        if (isBeta) findViewById<BottomNavigationView>(R.id.bottomNav).visibility = View.GONE
        if (!isBeta) findViewById<View>(R.id.betaCard).visibility = View.GONE
        showPage(R.id.navHome)

        findViewById<View>(R.id.btnShareStats).setOnClickListener { shareStats() }

        val shareReport = findViewById<MaterialButton>(R.id.btnShareReport)
        if (isBeta) {
            shareReport.visibility = View.VISIBLE
            shareReport.setOnClickListener { showReportDialog() }
        }
        findViewById<MaterialButton>(R.id.btnApplyReport).setOnClickListener {
            val code = Beta.apply(this, findViewById<EditText>(R.id.reportText).text.toString())
            if (code == null) {
                Toast.makeText(this, "That report isn't valid", Toast.LENGTH_SHORT).show()
            } else {
                findViewById<EditText>(R.id.reportText).setText("")
                populateTrain()
                refresh()
                Toast.makeText(this, "Report added for $code", Toast.LENGTH_SHORT).show()
            }
        }

        refresh()
        populateSecurity()
        populateApps()
        populateTrain()
        populatePermissions()

        window.decorView.postDelayed({
            allowCongrats = true
            if (!Prefs.onboarded(this)) showOnboarding()
            else if (isBeta && !Prefs.betaApproved(this)) showCodeGate()
            else showPendingCongrats()
        }, if (showIntro) 4800L else 500L)
    }

    // First-run guide: modern full-screen overlay, 4 steps
    private var onbStep = 0
    private var onbOverlay: View? = null
    private val onbTitles = arrayOf(
        "Skip ads.\nInstantly.",
        "What should we call you?",
        "One permission to go",
        "Choose your apps"
    )
    private val onbSubs = arrayOf(
        "AD SKIPPER taps the skip button for you — automatically, in the apps you choose.\n\nNo internet. No tracking. Everything stays on your phone.",
        "Shown on your home screen. You can change it later in Settings.",
        "AD SKIPPER needs Accessibility access to tap skip buttons. It only looks for skip buttons — your screen never leaves the device.",
        "Pick where ads should be skipped. YouTube is already selected — add more anytime."
    )

    private fun showOnboarding() {
        if (onbOverlay != null || Prefs.onboarded(this)) return
        val overlay = layoutInflater.inflate(R.layout.view_onboarding, null)
        onbOverlay = overlay
        onbStep = 0

        val dots = overlay.findViewById<LinearLayout>(R.id.onbDots)
        for (i in 0 until onbTitles.size) {
            dots.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginEnd = dp(8)
                }
                setBackgroundResource(android.R.color.transparent)
            })
        }

        overlay.findViewById<View>(R.id.onbPrimary).setOnClickListener {
            when (onbStep) {
                0 -> renderOnbStep(1)
                1 -> {
                    Prefs.setUserId(this, overlay.findViewById<EditText>(R.id.onbName).text.toString())
                    updateGreeting()
                    renderOnbStep(2)
                }
                2 -> {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    renderOnbStep(3)
                }
                else -> finishOnboarding(openApps = !isBeta)
            }
        }
        overlay.findViewById<View>(R.id.onbSecondary).setOnClickListener {
            if (onbStep == 0) finishOnboarding(false) else if (onbStep < 3) renderOnbStep(onbStep + 1) else finishOnboarding(false)
        }

        findViewById<ViewGroup>(android.R.id.content).addView(overlay)
        renderOnbStep(0, animate = false)
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(300).start()
    }

    private fun renderOnbStep(step: Int, animate: Boolean = true) {
        val overlay = onbOverlay ?: return
        onbStep = step
        val betaLast = isBeta && step == 3
        overlay.findViewById<TextView>(R.id.onbStep).text = "STEP ${step + 1} OF ${onbTitles.size}"
        overlay.findViewById<TextView>(R.id.onbTitle).text = if (betaLast) "You're ready" else onbTitles[step]
        overlay.findViewById<TextView>(R.id.onbSub).text =
            if (betaLast) "Enter your beta code on the next screen to start skipping." else onbSubs[step]
        val access = overlay.findViewById<TextView>(R.id.onbAccess)
        if (step == 3) {
            access.visibility = View.VISIBLE
            pollAccess(overlay, access)
        } else {
            access.visibility = View.GONE
        }
        overlay.findViewById<View>(R.id.onbNameBox).visibility = if (step == 1) View.VISIBLE else View.GONE
        if (step == 1) overlay.findViewById<EditText>(R.id.onbName).setText(Prefs.userId(this))
        overlay.findViewById<TextView>(R.id.onbPrimary).text = when (step) {
            0 -> "Get started"
            1 -> "Continue"
            2 -> "Enable access"
            else -> if (isBeta) "Start skipping" else "Choose apps"
        }
        overlay.findViewById<TextView>(R.id.onbSecondary).text = when (step) {
            0 -> "Skip setup"
            3 -> "Done"
            else -> "Skip"
        }

        val dots = overlay.findViewById<LinearLayout>(R.id.onbDots)
        for (i in 0 until dots.childCount) {
            val dot = dots.getChildAt(i)
            val active = i == step
            dot.layoutParams = LinearLayout.LayoutParams(if (active) dp(26) else dp(8), dp(8)).apply { marginEnd = dp(8) }
            val bg = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (active) Color.parseColor("#FF3B30") else Color.parseColor("#3A3A3A"))
            }
            dot.background = bg
        }

        if (animate) {
            val content = arrayOf(R.id.onbTitle, R.id.onbSub, R.id.onbNameBox, R.id.onbStep)
            for (id in content) {
                val v = overlay.findViewById<View>(id)
                v.alpha = 0f
                v.translationY = dp(18).toFloat()
                v.animate().alpha(1f).translationY(0f).setDuration(260).start()
            }
        }
    }

    private fun finishOnboarding(openApps: Boolean) {
        Prefs.setOnboarded(this, true)
        onbOverlay?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction {
            (onbOverlay?.parent as? ViewGroup)?.removeView(onbOverlay)
            onbOverlay = null
        }?.start() ?: run { onbOverlay = null }
        if (openApps) findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.navApps
        if (isBeta) window.decorView.postDelayed({ showCodeGate() }, 260)
    }

    // Beta flavour: one-time code gate after onboarding / before the app
    private fun showCodeGate() {
        if (codeGate != null || Prefs.betaApproved(this)) return
        val v = layoutInflater.inflate(R.layout.view_beta_code, null)
        codeGate = v
        val input = v.findViewById<EditText>(R.id.betaCodeInput)
        val err = v.findViewById<TextView>(R.id.betaCodeError)
        v.findViewById<MaterialButton>(R.id.btnBetaGo).setOnClickListener {
            val code = Beta.normalize(input.text.toString())
            if (!Beta.valid(code)) {
                err.visibility = View.VISIBLE
                return@setOnClickListener
            }
            Prefs.setBetaCode(this, code)
            Prefs.setBetaApproved(this, true)
            v.animate().alpha(0f).setDuration(220).withEndAction {
                (v.parent as? ViewGroup)?.removeView(v)
                codeGate = null
            }.start()
            Toast.makeText(this, "Beta code accepted", Toast.LENGTH_SHORT).show()
            refresh()
        }
        findViewById<ViewGroup>(android.R.id.content).addView(v)
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(250).start()
    }

    // Share a shareable image card (falls back to text if rendering fails)
    private fun shareStats() {
        try {
            ShareCard.share(this)
        } catch (e: Exception) {
            val labeled = Prefs.labeledCount(this) > 0
            val text = buildString {
                append("AD SKIPPER stats\n")
                append(Prefs.weekCount(this@MainActivity)).append(" ads skipped this week")
                append(" \u00b7 ").append(Prefs.lifetime(this@MainActivity)).append(" all-time")
                if (labeled) {
                    append(" \u00b7 ").append((Prefs.getSuccessRate(this@MainActivity) * 100).toInt()).append("% accuracy")
                }
                append("\nNo internet, no tracking \u2014 only skips.")
            }
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }, "Share stats"))
        }
    }

    // Beta flavour: hand the owner a report string (no network - share or copy)
    private fun showReportDialog() {
        val text = Beta.report(this, Prefs.betaCode(this))
        AlertDialog.Builder(this)
            .setTitle("My activity report")
            .setMessage(text)
            .setPositiveButton("Share") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }, "Share report"))
            }
            .setNegativeButton("Copy") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("AD SKIPPER report", text))
                Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // Stable flavour: whatever testers have reported back
    private fun renderBetaCodes() {
        if (!built) return
        val rows = findViewById<LinearLayout>(R.id.betaCodeRows)
        rows.removeAllViews()
        val reports = Prefs.betaReports(this)
            .entries.sortedByDescending { it.value.substringAfterLast(',').toLongOrNull() ?: 0L }
        val df = SimpleDateFormat("MMM d", Locale.getDefault())
        var totalSkips = 0
        var totalLabels = 0
        var totalCorrect = 0
        for ((code, r) in reports) {
            val p = r.split(",")
            val skips = p.getOrNull(0)?.toIntOrNull() ?: 0
            val labels = p.getOrNull(2)?.toIntOrNull() ?: 0
            val correct = p.getOrNull(3)?.toIntOrNull() ?: 0
            val ts = p.getOrNull(4)?.toLongOrNull() ?: 0L
            totalSkips += skips
            totalLabels += labels
            totalCorrect += correct
            val acc = if (labels > 0) " · ${correct * 100 / labels}% accurate" else ""
            val row = TextView(this).apply {
                textSize = 13f
                setPadding(0, dp(7), 0, dp(7))
                val s = SpannableString("$code  $skips skips$acc · synced ${df.format(Date(ts))}")
                s.setSpan(ForegroundColorSpan(Color.parseColor("#FF3B30")), 0, code.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                text = s
            }
            rows.addView(row)
        }
        findViewById<TextView>(R.id.betaSummary).text = when {
            reports.isEmpty() -> "No reports yet"
            else -> "${reports.size} tester${if (reports.size == 1) "" else "s"} reporting · $totalSkips ads skipped" +
                if (totalLabels > 0) " · ${totalCorrect * 100 / totalLabels}% accuracy" else ""
        }
        if (reports.isEmpty()) {
            rows.addView(TextView(this).apply {
                text = "Paste a tester's report below to add them."
                setTextColor(Color.parseColor("#9A9A9A"))
                textSize = 12f
                setPadding(0, dp(6), 0, dp(6))
            })
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // Launch splash: plays the AD SKIPPER logo animation once, then fades into the app
    private fun showSplash() {
        val splash = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        try {
            val web = WebView(this).apply {
                setBackgroundColor(Color.BLACK)
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                settings.javaScriptEnabled = false
                loadUrl("file:///android_asset/splash.html")
            }
            splash.addView(web, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } catch (e: Exception) {
            // No WebView provider on this device - show plain black instead of crashing
        }

        findViewById<ViewGroup>(android.R.id.content).addView(splash)

        splash.postDelayed({
            splash.animate().alpha(0f).setDuration(300)
                .withEndAction { (splash.parent as? ViewGroup)?.removeView(splash) }
        }, 4300)
    }

    private fun animateIn(pageId: Int) {
        val page = findViewById<View>(pageId) as? ViewGroup ?: return
        val dp = resources.displayMetrics.density
        for (i in 0 until page.childCount) {
            val child = page.getChildAt(i)
            child.alpha = 0f
            child.translationX = 90 * dp
            child.animate()
                .alpha(1f)
                .translationX(0f)
                .setStartDelay((i * 70).toLong())
                .setDuration(500)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun populateSecurity() {
        val rows = findViewById<LinearLayout>(R.id.securityRows)
        val status = findViewById<TextView>(R.id.securityStatus)
        rows.removeAllViews()

        val checks = SecurityChecker.run(this)
        val dp = resources.displayMetrics.density
        val passColor = Color.parseColor("#FFFFFF")
        val failColor = Color.parseColor("#FF3B30")
        val mutedColor = Color.parseColor("#9A9A9A")

        for (c in checks) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (7 * dp).toInt(), 0, (7 * dp).toInt())
            }
            val icon = TextView(this).apply {
                text = if (c.passed) "Y" else "!"
                setTextColor(if (c.passed) passColor else failColor)
                textSize = 16f
                gravity = Gravity.CENTER
                width = (26 * dp).toInt()
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = c.label
                setTextColor(passColor)
                textSize = 14f
            })
            col.addView(TextView(this).apply {
                text = c.detail
                setTextColor(mutedColor)
                textSize = 11f
            })
            row.addView(icon)
            row.addView(col)
            rows.addView(row)
        }

        val passed = checks.count { it.passed }
        val all = passed == checks.size
        status.text = if (all) "All $passed active" else "$passed/${checks.size} active"
        status.setTextColor(if (all) passColor else failColor)

        val notifyBtn = findViewById<View>(R.id.btnNotify)
        val needsNotify = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        notifyBtn.visibility = if (needsNotify) View.VISIBLE else View.GONE
        notifyBtn.setOnClickListener {
            if (Prefs.notifAsked(this)) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            } else {
                Prefs.setNotifAsked(this)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) populateSecurity()
    }

    private fun populateApps() {
        val rows = findViewById<LinearLayout>(R.id.appsRows)
        val countView = findViewById<TextView>(R.id.appsCount)
        rows.removeAllViews()
        val pm = packageManager
        val apps = Prefs.apps(this).sorted()
        val dp = resources.displayMetrics.density
        val textColor = Color.parseColor("#FFFFFF")
        val mutedColor = Color.parseColor("#9A9A9A")
        val outlineColor = Color.parseColor("#2A2A2A")
        val failColor = Color.parseColor("#FF3B30")
        countView.text = if (apps.size == 1) "1 app" else "${apps.size} apps"

        for (pkg in apps) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (7 * dp).toInt(), 0, (7 * dp).toInt())
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = label
                setTextColor(textColor)
                textSize = 14f
            })
            col.addView(TextView(this).apply {
                text = pkg
                setTextColor(mutedColor)
                textSize = 10f
            })
            val remove = TextView(this).apply {
                text = "X"
                setTextColor(failColor)
                textSize = 16f
                gravity = Gravity.CENTER
                width = (36 * dp).toInt()
                val tv = TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
                    setBackgroundResource(tv.resourceId)
                }
            }
            remove.setOnClickListener {
                Prefs.removeApp(this, pkg)
                populateApps()
            }
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(remove)
            rows.addView(row)
            if (pkg != apps.last()) {
                rows.addView(View(this).apply { setBackgroundColor(outlineColor) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp.toInt()))
            }
        }
    }

    private fun showAddAppDialog() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val enabled = Prefs.apps(this)
        val candidates = pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .filter { it.packageName != packageName && it.packageName !in enabled }
            .distinctBy { it.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }

        if (candidates.isEmpty()) {
            Toast.makeText(this, "All installed apps are already added", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = candidates.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val checked = BooleanArray(candidates.size)
        AlertDialog.Builder(this)
            .setTitle("Add apps")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("Add") { _, _ ->
                for (i in candidates.indices) if (checked[i]) Prefs.addApp(this, candidates[i].packageName)
                populateApps()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        when {
            pkg.contains("instagram") -> "Instagram"
            else -> pkg.split('.').getOrNull(1)?.replaceFirstChar { it.uppercase() } ?: pkg
        }
    }

    private fun updateGreeting() {
        val id = Prefs.userId(this)
        findViewById<TextView>(R.id.greeting).text =
            if (id.isBlank()) "Welcome back" else "Welcome back, $id"
    }

    private fun showPage(navId: Int) {
        val pages = mapOf(
            R.id.navHome to R.id.pageHome,
            R.id.navApps to R.id.pageApps,
            R.id.navTrain to R.id.pageTrain,
            R.id.navSettings to R.id.pageSettings,
            R.id.navUpdates to R.id.pageUpdates
        )
        for (p in pages.values) findViewById<View>(p).visibility = View.GONE
        pages[navId]?.let { findViewById<View>(it).visibility = View.VISIBLE }
        findViewById<ScrollView>(R.id.contentScroll).smoothScrollTo(0, 0)
        when (navId) {
            R.id.navHome -> {
                updateCharts()
                animateCount(Prefs.count(this), fromZero = true)
            }
            R.id.navTrain -> populateTrain()
            R.id.navSettings -> populatePermissions()
        }
        pages[navId]?.let { animateIn(it) }
    }

    private fun populateTrain() {
        // Re-learn from everything reviewed so far (idempotent, keyed per app)
        Prefs.learnFromFeedback(this)
        renderBetaCodes()
        renderAlerts()
        val samples = Prefs.eventCount(this)
        findViewById<TextView>(R.id.trainSamples).text = samples.toString()
        findViewById<TextView>(R.id.trainAccuracy).text = accuracyText()
        findViewById<View>(R.id.trainEmpty).visibility = if (samples == 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnTrain).visibility = if (samples == 0) View.GONE else View.VISIBLE
        renderAppBreakdown()

        val (week, month, year) = Prefs.milestoneStats(this)
        findViewById<TextView>(R.id.mHistWeek).text = week.toString()
        findViewById<TextView>(R.id.mHistMonth).text = month.toString()
        findViewById<TextView>(R.id.mHistYear).text = year.toString()
        val last = Prefs.milestoneHistory(this).lastOrNull()
        val df = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
        findViewById<TextView>(R.id.mHistLast).text = if (last == null) {
            "No milestones yet — hit 10 skips this week to start your streak."
        } else {
            "Last unlocked: ${last.second} ads · ${df.format(Date(last.first))}"
        }
    }

    private fun populatePermissions() {
        val on = isAccessibilityEnabled()
        val v = findViewById<TextView>(R.id.accessStatus)
        v.text = if (on) "On" else "Off"
        v.setTextColor(Color.parseColor(if (on) "#FFFFFF" else "#FF3B30"))
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = "$packageName/${SkipService::class.java.name}"
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, true) }
    }

    // Step 4 of onboarding: show live accessibility status and refresh until it turns on
    private fun pollAccess(overlay: View, row: TextView) {
        val on = isAccessibilityEnabled()
        row.text = if (on) "Accessibility: On" else "Accessibility: Off \u2014 enable AD SKIPPER in Settings"
        row.setTextColor(Color.parseColor(if (on) "#34C759" else "#FF3B30"))
        if (!on) overlay.postDelayed({
            if (onbOverlay === overlay && overlay.parent != null && onbStep == 3) pollAccess(overlay, row)
        }, 800)
    }

    private fun refresh() {
        if (::count.isInitialized) animateCount(Prefs.count(this))
        updateCharts()
        renderMilestones()
    }

    // Weekly milestone timeline under the graph
    private fun renderMilestones() {
        if (!::milestoneTimeline.isInitialized) return
        val week = Prefs.weekCount(this)
        val weekStart = Prefs.weekStart(this)
        val unlockedAt = Prefs.milestoneHistory(this)
            .filter { it.first >= weekStart }
            .associate { it.second to it.first }
        val df = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault())

        cycleLabel.text = "$week skips this week · resets Sunday 12:00 AM"
        milestoneTimeline.removeAllViews()
        for ((i, m) in Milestones.STEPS.withIndex()) {
            val done = week >= m
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            val dotCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val dot = TextView(this).apply {
                text = if (done) "✓" else ""
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dpSmall(22), dpSmall(22))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (done) {
                        setColor(Color.parseColor("#FF3B30"))
                    } else {
                        setStroke(dpSmall(2), Color.parseColor("#3A3A3A"))
                        setColor(Color.TRANSPARENT)
                    }
                }
            }
            dotCol.addView(dot)
            if (i < Milestones.STEPS.size - 1) {
                dotCol.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dpSmall(2), 0, 1f)
                    setBackgroundColor(Color.parseColor("#2A2A2A"))
                })
            }
            row.addView(dotCol, LinearLayout.LayoutParams(dpSmall(28), LinearLayout.LayoutParams.MATCH_PARENT))

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpSmall(10), 0, 0, dpSmall(14))
            }
            val title = TextView(this).apply {
                text = "$m ads skipped"
                textSize = 14f
                setTextColor(Color.parseColor(if (done) "#FFFFFF" else "#9A9A9A"))
                setTypeface(null, if (done) Typeface.BOLD else Typeface.NORMAL)
            }
            val sub = TextView(this).apply {
                text = if (done) {
                    unlockedAt[m]?.let { "Unlocked ${df.format(Date(it))}" } ?: "Unlocked this week"
                } else {
                    "${m - week} more to go"
                }
                textSize = 12f
                setTextColor(Color.parseColor("#9A9A9A"))
                setPadding(0, dpSmall(2), 0, 0)
            }
            textCol.addView(title)
            textCol.addView(sub)
            row.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            milestoneTimeline.addView(row)
        }
    }

    private fun dpSmall(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // Congratulation overlay after finishing a milestone (shown when the app opens)
    private fun showPendingCongrats() {
        val step = Prefs.pendingMilestone(this)
        if (step == 0 || onbOverlay != null || congratsOverlay != null) return
        val root = findViewById<ViewGroup>(android.R.id.content)
        val v = layoutInflater.inflate(R.layout.view_milestone_congrats, null)
        congratsOverlay = v

        val name = Prefs.userId(this).ifBlank { "friend" }
        v.findViewById<TextView>(R.id.congratsTitle).text = "$step ads skipped this week"
        v.findViewById<TextView>(R.id.congratsName).text = "Nice work, $name."
        v.findViewById<TextView>(R.id.congratsMsg).text =
            "Your agent is getting sharper. Give it a quick test so it stays that way."
        v.findViewById<TextView>(R.id.congratsInsight).text = Milestones.insight(this)

        val countView = v.findViewById<TextView>(R.id.congratsCount)
        ValueAnimator.ofInt(0, step).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener { countView.text = (it.animatedValue as Int).toString() }
            start()
        }

        val logo = v.findViewById<View>(R.id.congratsLogo)
        logo.scaleX = 0.4f
        logo.scaleY = 0.4f
        logo.animate().scaleX(1f).scaleY(1f).setDuration(420)
            .setInterpolator(android.view.animation.OvershootInterpolator()).start()

        val card = v.findViewById<View>(R.id.congratsCard)
        card.alpha = 0f
        card.translationY = dpSmall(40).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(320).start()

        v.findViewById<View>(R.id.congratsPrimary).setOnClickListener {
            Prefs.setPendingMilestone(this, 0)
            dismissCongrats()
            findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.navTrain
        }
        v.findViewById<View>(R.id.congratsSecondary).setOnClickListener {
            Prefs.setPendingMilestone(this, 0)
            dismissCongrats()
        }

        root.addView(v)
    }

    private fun dismissCongrats() {
        congratsOverlay?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction {
            (congratsOverlay?.parent as? ViewGroup)?.removeView(congratsOverlay)
            congratsOverlay = null
        }?.start() ?: run { congratsOverlay = null }
    }

    // Animated count-up for the hero number
    private fun animateCount(to: Int, fromZero: Boolean = false) {
        countAnimator?.cancel()
        val from = if (fromZero) 0 else shownCount
        if (from == to) { count.text = to.toString(); return }
        countAnimator = ValueAnimator.ofInt(from, to).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                shownCount = it.animatedValue as Int
                count.text = shownCount.toString()
            }
            start()
        }
    }

    private fun updateCharts() {
        val hourly = Prefs.getHourlyCounts(this, 24)
        val hourlyLabels = Array(24) { i ->
            val hour = (23 - i) % 24
            if (hour % 6 == 0) "${hour}h" else ""
        }
        hourlyChart.setData(hourly, hourlyLabels, "Last 24 Hours")

        findViewById<TextView>(R.id.homeAccuracy).text = accuracyText()
    }

    private fun renderAlerts() {
        if (!built) return
        val rows = findViewById<LinearLayout>(R.id.alertPhraseRows)
        rows.removeAllViews()
        val hits = Prefs.alertHits(this)
        findViewById<TextView>(R.id.alertSummary).text = if (hits == 0) {
            "No warnings detected yet"
        } else {
            "Detected $hits time${if (hits == 1) "" else "s"} \u00b7 snoozes auto-resume"
        }
        for (phrase in Prefs.alertPhrases(this)) {
            rows.addView(TextView(this).apply {
                text = "\u2022 $phrase"
                textSize = 13f
                setTextColor(Color.parseColor("#9A9A9A"))
                setPadding(0, dp(5), 0, dp(5))
                setOnClickListener {
                    Prefs.setAlertPhrases(this@MainActivity, Prefs.alertPhrases(this@MainActivity) - phrase)
                    Toast.makeText(this@MainActivity, "Phrase removed", Toast.LENGTH_SHORT).show()
                    renderAlerts()
                }
            })
        }
        val sw = findViewById<MaterialSwitch>(R.id.alertSwitch)
        sw.isChecked = Prefs.alertAutoSnooze(this)
        sw.setOnCheckedChangeListener { _, v -> Prefs.setAlertAutoSnooze(this, v) }
    }

    private fun showAddPhraseDialog() {
        val input = EditText(this).apply {
            hint = "e.g. accessibility detected"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Add warning phrase")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val p = input.text.toString().trim().lowercase()
                if (p.length < 3) {
                    Toast.makeText(this, "Phrase too short", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Prefs.setAlertPhrases(this, (Prefs.alertPhrases(this) + p).distinct())
                renderAlerts()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderAppBreakdown() {
        val card = findViewById<View>(R.id.appBreakdownCard)
        val rows = findViewById<LinearLayout>(R.id.appBreakdownRows)
        rows.removeAllViews()
        val skips = Prefs.appSkips(this)
        if (skips.isEmpty()) {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        val byPkg = HashMap<String, Pair<Int, Int>>()
        for (e in Prefs.getRecentEvents(this, 200)) {
            if (e.userLabel == -1) continue
            val p = e.pkg ?: Prefs.DEFAULT_PKG
            val cur = byPkg[p] ?: (0 to 0)
            byPkg[p] = (cur.first + if (e.userLabel == 1) 1 else 0) to (cur.second + 1)
        }
        for ((pkg, n) in skips.entries.sortedByDescending { it.value }) {
            val (correct, labels) = byPkg[pkg] ?: (0 to 0)
            val acc = if (labels > 0) " \u00b7 ${correct * 100 / labels}% accurate" else ""
            val name = appLabel(pkg)
            val s = SpannableString("$name  $n ${if (n == 1) "skip" else "skips"}$acc")
            s.setSpan(ForegroundColorSpan(Color.parseColor("#FFFFFF")), 0, name.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            s.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, name.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            rows.addView(TextView(this).apply {
                textSize = 13f
                setTextColor(Color.parseColor("#9A9A9A"))
                setPadding(0, dp(7), 0, dp(7))
                text = s
            })
        }
    }

    private fun accuracyText(): String {
        val labeled = Prefs.labeledCount(this)
        return if (labeled == 0) "-" else "${Math.round(Prefs.getSuccessRate(this) * 100)}%"
    }

    private fun showTrainingDialog() {
        val events = Prefs.getRecentEvents(this, 15)
        if (events.isEmpty()) {
            Toast.makeText(this, "No recent events to review", Toast.LENGTH_SHORT).show()
            return
        }

        val rows = events.map { e ->
            val timeStr = dateFormat.format(Date(e.timestamp))
            val app = e.pkg?.let { appLabel(it) } ?: "YouTube"
            val actionStr = if (e.wasClicked) "clicked" else "detected"
            val base = "$timeStr  ·  $app  ·  $actionStr"
            val tag = when (e.userLabel) {
                1 -> "  ● correct"
                0 -> "  ● wrong"
                2 -> "  ● missed"
                else -> "  ● unlabeled"
            }
            val color = when (e.userLabel) {
                1 -> Color.parseColor("#34C759")
                0 -> Color.parseColor("#FF3B30")
                2 -> Color.parseColor("#FF9500")
                else -> Color.parseColor("#9A9A9A")
            }
            SpannableString(base + tag).apply {
                setSpan(ForegroundColorSpan(color), base.length, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Review & train")
            .setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, rows)) { _, idx ->
                showLabelDialog(events[idx], idx)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showLabelDialog(event: Prefs.TrainEvent, index: Int) {
        // Buttons instead of setItems: message + items list doesn't render on some devices
        AlertDialog.Builder(this)
            .setTitle("Label this action")
            .setMessage("${event.pkg?.let { appLabel(it) } ?: "YouTube"}\n${dateFormat.format(Date(event.timestamp))}\nID: ${event.viewId ?: "text"}\nText: ${event.text ?: "-"}")
            .setPositiveButton("Correct") { _, _ ->
                Prefs.labelEvent(this, index, 1); Prefs.learnFromFeedback(this); refresh(); populateTrain()
            }
            .setNeutralButton("Missed") { _, _ ->
                Prefs.labelEvent(this, index, 2); Prefs.learnFromFeedback(this); refresh(); populateTrain()
                Toast.makeText(this, "Learned from missed skip", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Wrong") { _, _ ->
                Prefs.labelEvent(this, index, 0); Prefs.learnFromFeedback(this); refresh(); populateTrain()
            }
            .show()
    }
}
