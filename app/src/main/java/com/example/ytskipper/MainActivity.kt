package com.example.ytskipper

import android.animation.ValueAnimator
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.BaseAdapter
import android.widget.CheckedTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONObject

class MainActivity : Activity() {
    companion object {
        private var lastPage: Int? = null
        const val EXTRA_SHARE_CARD = "share_card"
    }

    private val isBeta = BuildConfig.FLAVOR == "beta"
    private var codeGate: View? = null
    private lateinit var count: TextView
    private lateinit var hourlyChart: SkipChartView
    private lateinit var milestoneTimeline: LinearLayout
    private lateinit var cycleLabel: TextView
    private lateinit var recentList: LinearLayout
    private lateinit var controlStatus: TextView
    private lateinit var btnPause: MaterialButton
    private lateinit var btnSnooze: MaterialButton
    private var congratsOverlay: View? = null
    private var allowCongrats = false
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var lockSwitch: MaterialSwitch
    private lateinit var delaySlider: Slider
    private lateinit var delayValue: TextView
    private var built = false
    private var themeReady = false
    private var shownCount = 0
    private var countAnimator: ValueAnimator? = null
    private var authAt = 0L
    private var authInProgress = false
    private var shareOnBuild = false
    private val AUTH_WINDOW_MS = 60_000L
    private val REQ_BACKUP = 501
    private val REQ_RESTORE = 502
    private val dateFormat = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val light = prefs.getBoolean("old_theme", false)
        val cfg = Configuration(newBase.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES)
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Prefs.setNotifAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        WeeklySummary.schedule(this)
        shareOnBuild = intent?.getBooleanExtra(EXTRA_SHARE_CARD, false) == true
        ensureAuth()
    }

    override fun onResume() {
        super.onResume()
        if (built) {
            ensureAuth(); refresh(); populatePermissions(); populateTrain()
            if (allowCongrats) showPendingCongrats()
            maybeShowWeeklyRecap()
        }
        handler.post(liveTicker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(liveTicker)
    }

    // Live card updates while the Learn page is on screen (no stand-by)
    private val handler = Handler(Looper.getMainLooper())
    private var perfSig = 0L
    private var breakdownSig = ""
    private val liveTicker = object : Runnable {
        override fun run() {
            if (built && findViewById<View>(R.id.pageTrain).visibility == View.VISIBLE) {
                renderPerformance()
                renderAppBreakdown()
            }
            handler.postDelayed(this, 1000L)
        }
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
        if (res == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            when (req) {
                REQ_BACKUP -> runCatching {
                    writeText(uri, Prefs.backupJson(this))
                }.onSuccess {
                    showDataStatus("Backup saved", true)
                }.onFailure {
                    Log.e("MainActivity", "backup failed", it)
                    showDataStatus("Backup failed", false)
                }
                REQ_RESTORE -> runCatching {
                    val json = readText(uri)
                    val n = Prefs.restoreJson(this, json)
                    AdLearner.invalidate()
                    n
                }.onSuccess { n ->
                    refresh()
                    populatePermissions()
                    populateTrain()
                    showDataStatus("Restored $n settings", true)
                }.onFailure {
                    Log.e("MainActivity", "restore failed", it)
                    showDataStatus("Restore failed - not a valid backup", false)
                }
            }
        }
    }

    private fun writeText(uri: Uri, text: String) {
        contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            ?: throw IllegalStateException("cannot open file")
    }

    private fun readText(uri: Uri): String =
        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: throw IllegalStateException("cannot read file")

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private val hideDataStatus = Runnable {
        findViewById<TextView>(R.id.dataStatus)?.animate()
            ?.alpha(0f)?.translationY(dp(6).toFloat())?.setDuration(180)
            ?.withEndAction {
                findViewById<TextView>(R.id.dataStatus)?.visibility = View.GONE
            }?.start()
    }

    private fun showDataStatus(msg: String, ok: Boolean) {
        val v = findViewById<TextView>(R.id.dataStatus) ?: return
        v.text = (if (ok) "\u2713 " else "! ") + msg
        v.setTextColor(getColor(if (ok) R.color.good else R.color.red))
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = dp(10).toFloat()
        v.scaleX = 0.97f
        v.scaleY = 0.97f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        v.removeCallbacks(hideDataStatus)
        v.postDelayed(hideDataStatus, 2600)
    }

    private fun buildUi() {
        built = true
        setContentView(R.layout.activity_main)
        applyTheme(findViewById(R.id.rootLayout), Prefs.oldTheme(this))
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
        recentList = findViewById(R.id.recentList)
        controlStatus = findViewById(R.id.controlStatus)
        btnPause = findViewById(R.id.btnPause)
        btnSnooze = findViewById(R.id.btnSnooze)
        btnPause.setOnClickListener {
            val on = Prefs.enabled(this)
            Prefs.setEnabled(this, !on)
            if (!on) {
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
            }
            sendService(if (on) SkipService.ACTION_PAUSE else SkipService.ACTION_RESUME)
            renderControl()
        }
        btnSnooze.setOnClickListener {
            if (Prefs.isSnoozed(this)) {
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
                sendService(SkipService.ACTION_RESUME)
            } else {
                Prefs.setSnooze(this, System.currentTimeMillis() + 60 * 60_000L)
                sendService(SkipService.ACTION_SNOOZE, 60)
            }
            renderControl()
        }
        val themeGroup = findViewById<MaterialButtonToggleGroup>(R.id.themeGroup)
        themeGroup.check(if (Prefs.oldTheme(this)) R.id.btnThemeOld else R.id.btnThemeCurrent)
        run {
            val whiteout = Prefs.oldTheme(this)
            val active = findViewById<MaterialButton>(if (whiteout) R.id.btnThemeOld else R.id.btnThemeCurrent)
            val inactive = findViewById<MaterialButton>(if (whiteout) R.id.btnThemeCurrent else R.id.btnThemeOld)
            val activeBg = if (whiteout) Color.BLACK else Color.WHITE
            active.backgroundTintList = ColorStateList.valueOf(activeBg)
            active.strokeColor = ColorStateList.valueOf(activeBg)
            active.setTextColor(if (whiteout) Color.WHITE else Color.BLACK)
            inactive.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            inactive.strokeColor = getColorStateList(R.color.divider)
            inactive.setTextColor(getColor(R.color.text_primary))
        }
        themeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked || !themeReady) return@addOnButtonCheckedListener
            Prefs.setOldTheme(this, id == R.id.btnThemeOld)
            recreate()
        }
        themeGroup.post {
            themeReady = true
            themeGroup.check(if (Prefs.oldTheme(this)) R.id.btnThemeOld else R.id.btnThemeCurrent)
        }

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
        val autoPaySwitch = findViewById<MaterialSwitch>(R.id.paymentAutoSwitch)
        findViewById<MaterialSwitch>(R.id.safeAppsSwitch).apply {
            isChecked = Prefs.safeGuard(this@MainActivity)
            autoPaySwitch.isEnabled = isChecked
            setOnCheckedChangeListener { _, v ->
                Prefs.setSafeGuard(this@MainActivity, v)
                autoPaySwitch.isEnabled = v
            }
        }
        autoPaySwitch.apply {
            isChecked = Prefs.autoPausePay(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setAutoPausePay(this@MainActivity, v) }
        }
        findViewById<MaterialButton>(R.id.btnHelp).setOnClickListener { showHelp() }
        findViewById<MaterialButton>(R.id.btnPaymentPause).setOnClickListener { showPaymentPauseDialog() }
        findViewById<MaterialButton>(R.id.btnWeeklyRecap).setOnClickListener { showWeeklyRecap(manual = true) }
        findViewById<MaterialButton>(R.id.btnAddPhrase).setOnClickListener { showAddPhraseDialog() }
        findViewById<MaterialButton>(R.id.btnReportMiss).setOnClickListener { reportMissedAd() }
        findViewById<MaterialButton>(R.id.btnReportWrong).setOnClickListener { reportWrongClick() }
        findViewById<View>(R.id.btnAlertInfo).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Security alerts")
                .setMessage(
                    "When another app warns about accessibility, the agent snoozes " +
                        "itself for 15 minutes and resumes on its own."
                )
                .setPositiveButton("Got it", null)
                .show()
        }
        findViewById<MaterialButton>(R.id.btnReset).setOnClickListener {
            Prefs.resetCount(this); refresh()
        }
        findViewById<MaterialButton>(R.id.btnBackup).setOnClickListener {
            val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "adskipper-backup-$stamp.json")
            }, REQ_BACKUP)
        }
        findViewById<MaterialButton>(R.id.btnRestore).setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, REQ_RESTORE)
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
        findViewById<MaterialSwitch>(R.id.updateReminderSwitch).apply {
            isChecked = Prefs.updateReminder(this@MainActivity)
            setOnCheckedChangeListener { _, v ->
                Prefs.setUpdateReminder(this@MainActivity, v)
                if (v) UpdateReminder.schedule(this@MainActivity, true) else UpdateReminder.cancel(this@MainActivity)
            }
        }
        if (Prefs.updateReminder(this)) UpdateReminder.schedule(this)

        findViewById<MaterialButton>(R.id.btnAddApp).setOnClickListener { showAddAppDialog() }

        findViewById<MaterialButton>(R.id.btnIgMode).setOnClickListener {
            if (isBeta) return@setOnClickListener
            Prefs.setIgMode(this, nextMode(Prefs.igMode(this)))
            renderMoreAds()
        }
        findViewById<MaterialButton>(R.id.btnWaMode).setOnClickListener {
            if (isBeta) return@setOnClickListener
            Prefs.setWaMode(this, nextMode(Prefs.waMode(this)))
            renderMoreAds()
        }
        findViewById<BottomNavigationView>(R.id.bottomNav).setOnNavigationItemSelectedListener { item ->
            showPage(item.itemId)
            true
        }
        if (isBeta) findViewById<BottomNavigationView>(R.id.bottomNav).visibility = View.GONE
        if (!isBeta) findViewById<View>(R.id.betaCard).visibility = View.GONE
        val startPage = lastPage ?: R.id.navHome
        findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = startPage
        showPage(startPage)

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
        if (shareOnBuild) {
            shareOnBuild = false
            window.decorView.postDelayed({ if (built) shareStats() }, if (showIntro) 5200L else 1200L)
        }
    }

    // First-run guide: modern full-screen overlay, 4 steps
    private var onbStep = 0
    private var onbOverlay: View? = null
    private val onbTitles = arrayOf(
        "Ads skip\nthemselves",
        "What should we call you?",
        "One permission to go",
        "Choose your apps"
    )
    private val onbSubs = arrayOf(
        "Ad Skipper taps the skip button for you — automatically, in the apps you choose. It can also skip Instagram and WhatsApp Status ads, and train on ad labels in a few social apps.\n\nNo internet. No tracking. WhatsApp messages are never read or stored.",
        "Shown on your home screen. You can change it later in Settings.",
        "Ad Skipper needs Accessibility access to find Skip buttons and small “Ad” labels in Instagram and WhatsApp Status. WhatsApp messages are never read or stored. Your screen never leaves the device.",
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
                    if (!isAccessibilityEnabled()) {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    renderOnbStep(3)
                }
                else -> finishOnboarding(openApps = !isBeta)
            }
        }
        overlay.findViewById<View>(R.id.onbSecondary).setOnClickListener {
            if (onbStep == 0) finishOnboarding(false) else if (onbStep < 3) renderOnbStep(onbStep + 1) else finishOnboarding(false)
        }
        overlay.findViewById<View>(R.id.onbInstallHelp).setOnClickListener { showHelp() }

        findViewById<ViewGroup>(android.R.id.content).addView(overlay)
        renderOnbStep(Prefs.onbStep(this), animate = false)
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(300).start()
    }

    private fun renderOnbStep(step: Int, animate: Boolean = true) {
        val overlay = onbOverlay ?: return
        onbStep = step
        Prefs.setOnbStep(this, step)
        val betaLast = isBeta && step == 3
        overlay.findViewById<TextView>(R.id.onbStep).text = "Step ${step + 1} of ${onbTitles.size}"
        overlay.findViewById<TextView>(R.id.onbTitle).text = if (betaLast) "You're ready" else onbTitles[step]
        overlay.findViewById<TextView>(R.id.onbSub).text =
            if (betaLast) "Enter your beta code on the next screen to start skipping." else onbSubs[step]
        val access = overlay.findViewById<TextView>(R.id.onbAccess)
        if (step == 2 || step == 3) {
            access.visibility = View.VISIBLE
            pollAccess(overlay, access)
        } else {
            access.visibility = View.GONE
        }
        overlay.findViewById<View>(R.id.onbNameBox).visibility = if (step == 1) View.VISIBLE else View.GONE
        overlay.findViewById<View>(R.id.onbInstallHelp).visibility =
            if (step == 1 || step == 2) View.VISIBLE else View.GONE
        if (step == 1) overlay.findViewById<EditText>(R.id.onbName).setText(Prefs.userId(this))
        overlay.findViewById<TextView>(R.id.onbPrimary).text = when (step) {
            0 -> "Get started"
            1 -> "Continue"
            2 -> if (isAccessibilityEnabled()) "Continue" else "Enable access"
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
            dot.layoutParams = LinearLayout.LayoutParams(if (active) dp(24) else dp(8), dp(8)).apply { marginEnd = dp(8) }
            val bg = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (active) getColor(R.color.red) else getColor(R.color.divider))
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
        Prefs.setOnbStep(this, 0)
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
            .entries.sortedByDescending { it.value.split(",").getOrNull(4)?.toLongOrNull() ?: 0L }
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
            val waSeen = p.getOrNull(9)?.toIntOrNull() ?: 0
            val learnReviews = try {
                val raw = p.getOrNull(13).orEmpty()
                if (raw.isBlank()) 0 else
                    JSONObject(String(Base64.decode(raw, Base64.NO_WRAP))).optInt("reviews")
            } catch (e: Exception) {
                0
            }
            totalSkips += skips
            totalLabels += labels
            totalCorrect += correct
            val acc = if (labels > 0) " · ${correct * 100 / labels}% accurate" else ""
            val extra = buildString {
                if (waSeen > 0) append(" · WA $waSeen")
                if (learnReviews > 0) append(" · $learnReviews trained")
            }
            val row = TextView(this).apply {
                textSize = 13f
                setPadding(0, dp(8), 0, dp(8))
                val s = SpannableString("$code  $skips skips$acc$extra · synced ${df.format(Date(ts))}")
                s.setSpan(ForegroundColorSpan(getColor(R.color.red)), 0, code.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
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
                setTextColor(getColor(R.color.text_muted))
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
            child.translationY = 12 * dp
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay((i * 40).toLong())
                .setDuration(400)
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
        val textColor = getColor(R.color.text_primary)
        val passColor = getColor(R.color.good)
        val failColor = getColor(R.color.red)
        val mutedColor = getColor(R.color.text_muted)

        for (c in checks) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            }
            val icon = TextView(this).apply {
                text = "•"
                setTextColor(if (c.passed) passColor else failColor)
                textSize = 14f
                gravity = Gravity.CENTER
                width = (22 * dp).toInt()
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = c.label
                setTextColor(textColor)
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
        val textColor = getColor(R.color.text_primary)
        val mutedColor = getColor(R.color.text_muted)
        val outlineColor = getColor(R.color.divider)
        countView.text = if (apps.size == 1) "1 app" else "${apps.size} apps"

        for (pkg in apps) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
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
                text = "×"
                setTextColor(mutedColor)
                textSize = 20f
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
            .filter { !it.packageName.startsWith(packageName) && it.packageName !in enabled }
            .distinctBy { it.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }

        if (candidates.isEmpty()) {
            Toast.makeText(this, "All installed apps are already added", Toast.LENGTH_SHORT).show()
            return
        }

        val checked = HashSet<String>()
        var shown = candidates
        val list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = shown.size
            override fun getItem(position: Int): Any = shown[position]
            override fun getItemId(position: Int): Long = shown[position].packageName.hashCode().toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tv = (convertView ?: layoutInflater.inflate(
                    android.R.layout.simple_list_item_multiple_choice, parent, false
                )) as CheckedTextView
                val ai = shown[position]
                val icon = ai.loadIcon(pm)
                icon.setBounds(0, 0, dp(28), dp(28))
                tv.text = pm.getApplicationLabel(ai)
                tv.setCompoundDrawables(icon, null, null, null)
                tv.compoundDrawablePadding = dp(14)
                tv.setPadding(dp(16), dp(4), dp(16), dp(4))
                return tv
            }
        }
        list.adapter = adapter

        fun renderList() {
            adapter.notifyDataSetChanged()
            for (i in shown.indices) list.setItemChecked(i, checked.contains(shown[i].packageName))
        }

        list.setOnItemClickListener { _, _, pos, _ ->
            val pkg = shown[pos].packageName
            if (!checked.add(pkg)) checked.remove(pkg)
            list.setItemChecked(pos, checked.contains(pkg))
        }

        val search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine(true)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(getColor(R.color.surface))
                setStroke(dp(1), getColor(R.color.divider))
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim().orEmpty()
                shown = if (q.isEmpty()) candidates
                else candidates.filter {
                    pm.getApplicationLabel(it).toString().contains(q, ignoreCase = true)
                }
                renderList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        renderList()

        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), 0)
            addView(search)
            addView(list, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(360)
            ).apply { topMargin = dp(8) })
        }

        AlertDialog.Builder(this)
            .setTitle("Add apps")
            .setView(view)
            .setPositiveButton("Add") { _, _ ->
                for (pkg in checked) Prefs.addApp(this, pkg)
                populateApps()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        when {
            Config.isLearnApp(pkg) -> Config.appName(pkg)
            pkg.contains("whatsapp") -> "WhatsApp"
            pkg.contains("instagram") -> "Instagram"
            else -> pkg.split('.').getOrNull(1)?.replaceFirstChar { it.uppercase() } ?: pkg
        }
    }

    private fun updateGreeting() {
        val id = Prefs.userId(this)
        findViewById<TextView>(R.id.greeting).text =
            if (id.isBlank()) "Auto-skips ads on this phone" else "Hi, $id"
        updateAgentStatus()
    }

    private fun updateAgentStatus() {
        if (!built) return
        val tv = findViewById<TextView>(R.id.agentStatus)
        val apps = AdLearner.load(this).apps?.values ?: emptyList()
        val active = apps.count { it.mode == "active" }
        val learning = apps.count { it.mode == "learn" }
        val parts = mutableListOf<String>()
        when {
            active > 0 -> parts += "Agent active in $active app" + if (active == 1) "" else "s"
            learning > 0 -> parts += "Agent training in $learning app" + if (learning == 1) "" else "s"
        }
        if (Prefs.labeledCount(this) > 0) {
            parts += "${Math.round(Prefs.getSuccessRate(this) * 100)}% accuracy"
        }
        val last = Prefs.getRecentEvents(this, 50).maxOfOrNull { it.timestamp } ?: 0L
        if (last > 0) {
            val m = (System.currentTimeMillis() - last) / 60000
            parts += "updated " + when {
                m < 1 -> "just now"
                m < 60 -> "${m}m ago"
                m < 1440 -> "${m / 60}h ago"
                else -> "${m / 1440}d ago"
            }
        }
        tv.text = parts.joinToString(" \u00b7 ")
        tv.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showPage(navId: Int) {
        lastPage = navId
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
                updateAgentStatus()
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
        renderPerformance()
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

    private fun applyTheme(root: View, light: Boolean) {
        if (root is MaterialCardView) {
            root.strokeWidth = dp(1)
            root.strokeColor = getColor(R.color.divider)
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) applyTheme(root.getChildAt(i), light)
        }
        if (root.id == R.id.heroCard) {
            root.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(getColor(R.color.hero_bg))
            }
        }
        if (root.id == R.id.rootLayout) {
            window.statusBarColor = getColor(R.color.bg)
            window.navigationBarColor = getColor(R.color.bg)
            window.decorView.systemUiVisibility = if (light) {
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                0
            }
        }
    }

    private fun populatePermissions() {
        val on = isAccessibilityEnabled()
        val v = findViewById<TextView>(R.id.accessStatus)
        v.text = if (on) "On" else "Off"
        v.setTextColor(getColor(if (on) R.color.good else R.color.red))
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
        row.text = if (on) "Accessibility: On" else "Accessibility: Off \u2014 enable Ad Skipper in Settings"
        row.setTextColor(getColor(if (on) R.color.good else R.color.red))
        if (onbStep == 2) {
            overlay.findViewById<TextView>(R.id.onbPrimary).text =
                if (on) "Continue" else "Enable access"
        }
        if (!on) overlay.postDelayed({
            if (onbOverlay === overlay && overlay.parent != null &&
                (onbStep == 2 || onbStep == 3)
            ) pollAccess(overlay, row)
        }, 800)
    }

    private fun sendService(action: String, minutes: Int = 0) {
        try {
            startService(Intent(this, SkipService::class.java).setAction(action).apply {
                if (minutes > 0) putExtra(SkipService.EXTRA_MINUTES, minutes)
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Accessibility service is off", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderControl() {
        if (!::controlStatus.isInitialized) return
        val on = Prefs.enabled(this)
        val snoozed = Prefs.isSnoozed(this)
        controlStatus.text = when {
            snoozed -> "Snoozed \u00b7 ${Prefs.snoozeMinutesLeft(this)} min left"
            !on -> "Skipping is off"
            else -> "Skipping on"
        }
        btnPause.text = if (on) "Pause" else "Resume"
        btnSnooze.visibility = if (on) View.VISIBLE else View.GONE
        btnSnooze.text = if (snoozed) "Resume now" else "Snooze 1 h"
    }

    private fun renderRecent() {
        if (!::recentList.isInitialized) return
        recentList.removeAllViews()
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val events = Prefs.getRecentEvents(this, 60)
            .filter { it.wasClicked && it.timestamp >= cutoff }
            .take(4)
        if (events.isEmpty()) {
            recentList.addView(TextView(this).apply {
                text = "No skips yet \u2014 they'll show up here."
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dpSmall(4), 0, 0)
            })
            return
        }
        for ((i, e) in events.withIndex()) {
            val pkg = e.pkg ?: continue
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpSmall(8), 0, dpSmall(8))
            }
            row.addView(TextView(this).apply {
                text = appLabel(pkg)
                textSize = 14f
                setTextColor(getColor(R.color.text_primary))
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = ago(e.timestamp)
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
            })
            row.setOnClickListener { openApp(pkg) }
            recentList.addView(row)
            if (i < events.size - 1) {
                recentList.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpSmall(1))
                    setBackgroundColor(getColor(R.color.divider))
                })
            }
        }
    }

    private fun ago(ts: Long): String {
        val m = (System.currentTimeMillis() - ts) / 60000
        return when {
            m < 1 -> "just now"
            m < 60 -> "${m}m ago"
            m < 1440 -> "${m / 60}h ago"
            else -> "${m / 1440}d ago"
        }
    }

    private fun openApp(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) {
            try {
                startActivity(i)
            } catch (e: Exception) {
                Toast.makeText(this, "Could not open app", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "App not installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showHelp() {
        AlertDialog.Builder(this)
            .setTitle("Help & troubleshooting")
            .setMessage(
                "PLAY PROTECT SAYS \"APP BLOCKED TO PROTECT YOUR DEVICE\"\n\n" +
                    "Google automatically blocks apps downloaded from a browser, chat or file manager that ask for Accessibility. It is a blanket rule for all Accessibility apps (AD SKIPPER only uses it to tap Skip), not a malware finding \u2014 and this dialog has no \"Install anyway\" button.\n\n" +
                    "EASIEST \u2014 install with scanning off:\n" +
                    "1. Play Store \u2192 profile \u2192 Play Protect \u2192 gear \u2192 turn off \"Scan apps with Play Protect\"\n" +
                    "2. Open the APK and install, then turn scanning back on if you like\n" +
                    "3. Settings \u2192 Apps \u2192 AD SKIPPER \u2192 three dots \u2192 Allow restricted settings\n" +
                    "If Play Protect blocks it again after scanning is back on, use ADB below.\n\n" +
                    "OR \u2014 install from a computer with ADB (no need to turn scanning off):\n" +
                    "adb install -r <downloaded-apk-file>\n\n" +
                    "BANK / UPI APPS WARN ABOUT ACCESSIBILITY\n\n" +
                    "Banking and payment apps block or warn about any accessibility service.\n" +
                    "\u2022 AD SKIPPER goes idle automatically in bank, UPI and wallet apps \u2014 it never reads or taps anything there.\n" +
                    "\u2022 Its status notification shows \"Standing by \u00b7 <App> open\".\n" +
                    "\u2022 Toggle this in Settings \u2192 Pause in banking apps.\n" +
                    "\u2022 When a bank/UPI app opens, AD SKIPPER notifies you to pause first. Tap \"Pause skipping\", pay, then open the \"AD SKIPPER paused for payments\" notification to turn Accessibility back on.\n" +
                    "\u2022 Prefer automatic? Turn on Settings \u2192 Auto-pause in payment apps. Resume is still manual (Android does not let an app re-enable Accessibility itself).\n" +
                    "\u2022 Google Pay says \"Payments blocked for safety\": tap \"Pause before paying\" above; restart once if still blocked.\n" +
                    "\u2022 If an app still refuses, switch AD SKIPPER off in Settings \u2192 Accessibility while using it."
            )
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun showPaymentPauseDialog() {
        AlertDialog.Builder(this)
            .setTitle("Payments blocked for safety?")
            .setMessage(
                "Google Pay (and some bank apps) pause payments whenever a sideloaded accessibility app is on. " +
                    "AD SKIPPER is sideloaded, so this is not a bug in the app \u2014 and it cannot be bypassed safely.\n\n" +
                    "1. Tap \"Pause & pay now\" \u2014 accessibility turns off.\n" +
                    "2. Open Google Pay / your UPI app and pay.\n" +
                    "   Still blocked? Restart your phone once, then pay before turning accessibility back on.\n" +
                    "3. After paying, tap the \"AD SKIPPER paused for payments\" notification (or open Settings \u2192 Accessibility) " +
                    "and switch AD SKIPPER back on.\n\n" +
                    "Tip: turn on Settings \u2192 Auto-pause in payment apps to do step 1 automatically when a bank or UPI app opens. " +
                    "Re-enabling Accessibility is still manual.\n\n" +
                    "Paying with Paytm, PhonePe, BHIM, or your bank's own UPI app often avoids this check."
            )
            .setPositiveButton("Pause & pay now") { _, _ ->
                startService(
                    Intent(this, SkipService::class.java).setAction(SkipService.ACTION_PAYMENT_PAUSE)
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWeeklyRecap(manual: Boolean = false) {
        val week = Prefs.weekCount(this)
        if (!manual && week <= 0) return
        val (_, month, year) = Prefs.milestoneStats(this)
        val lifetime = Prefs.lifetime(this)
        val mins = maxOf(1, week * 4L / 60)
        val msg = if (week <= 0) {
            "No skips this week yet \u2014 they'll show up here once ads appear."
        } else {
            "You skipped $week ${if (week == 1) "ad" else "ads"} this week \u2014 about $mins min saved.\n\n" +
                "This month: $month \u00b7 This year: $year \u00b7 All-time: $lifetime"
        }
        AlertDialog.Builder(this)
            .setTitle("Your week in ads")
            .setMessage(msg)
            .setPositiveButton("Share card") { _, _ -> shareStats() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun maybeShowWeeklyRecap() {
        if (onbOverlay != null || !built) return
        if (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) return
        val start = Prefs.weekStart(this)
        if (Prefs.weeklyRecapAt(this) == start) return
        if (Prefs.weekCount(this) <= 0) return
        Prefs.setWeeklyRecapAt(this, start)
        window.decorView.postDelayed({
            if (onbOverlay == null && !isFinishing) showWeeklyRecap()
        }, 1200)
    }

    private fun refresh() {
        if (::count.isInitialized) animateCount(Prefs.count(this))
        updateCharts()
        updateAgentStatus()
        renderMilestones()
        renderRecent()
        renderMoreAds()
        renderControl()
    }

    private fun nextMode(mode: String): String = when (mode) {
        "off" -> "learn"
        "learn" -> "active"
        else -> "off"
    }

    private fun skipsWord(n: Int): String = if (n == 1) "skip" else "skips"

    private fun modeLabel(mode: String): String = when (mode) {
        "active" -> "Auto-skip"
        "off" -> "Off"
        else -> "Practice"
    }

    private fun renderMoreAds() {
        if (!built) return
        val ig = findViewById<MaterialButton>(R.id.btnIgMode)
        val wa = findViewById<MaterialButton>(R.id.btnWaMode)
        ig.text = if (isBeta) "Instagram · Train only" else "Instagram · ${modeLabel(InstaAds.effectiveMode(this))}"
        wa.text = if (isBeta) "WhatsApp · Train only" else "WhatsApp · ${modeLabel(WaAds.effectiveMode(this))}"
        ig.isEnabled = !isBeta
        wa.isEnabled = !isBeta
        ig.alpha = if (isBeta) 0.6f else 1f
        wa.alpha = if (isBeta) 0.6f else 1f

        val igSeen = Prefs.igSeen(this)
        val waSeen = Prefs.waSeen(this)
        findViewById<TextView>(R.id.moreStats).text = if (igSeen + waSeen == 0) {
            "No ad labels seen yet"
        } else {
            "Instagram: $igSeen seen, ${Prefs.igWould(this)} would · " +
                "WhatsApp: $waSeen seen, ${Prefs.waWould(this)} would"
        }
        val patterns = Prefs.learnedCount(this)
        findViewById<TextView>(R.id.learnLine).text =
            "Trains automatically \u00b7 $patterns pattern${if (patterns == 1) "" else "s"} trained"
        applyLearningLock()
    }

    private fun learnReviews(): Int =
        (AdLearner.load(this).reviews + Prefs.igSeen(this) + Prefs.waSeen(this))
            .coerceAtMost(Config.TRAIN_LIMIT)

    private fun learningComplete(): Boolean =
        learnReviews() >= Config.TRAIN_LIMIT

    private fun applyLearningLock() {
        if (!built) return
        val done = learningComplete()
        findViewById<View>(R.id.moreAdsCard).visibility = View.VISIBLE
        findViewById<View>(R.id.moreAdsCard).alpha = 1f
        for (id in intArrayOf(R.id.btnIgMode, R.id.btnWaMode)) {
            findViewById<View>(id).isEnabled = !isBeta
        }
    }

    private fun perfScore(): Pair<Int, Int> {
        var correct = 0
        var total = 0
        for (e in Prefs.getRecentEvents(this, 200)) {
            val ok = when (e.userLabel) {
                1 -> true
                0, 2 -> false
                else -> e.wasClicked
            }
            total++
            if (ok) correct++
        }
        return correct to total
    }

    private fun renderPerformance() {
        if (!built) return
        val events = Prefs.getRecentEvents(this, 200).reversed()
        var correct = 0
        var total = 0
        val points = ArrayList<Float>()
        for (e in events) {
            val ok = when (e.userLabel) {
                1 -> true
                0, 2 -> false
                else -> e.wasClicked
            }
            total++
            if (ok) correct++
            points.add(correct.toFloat() / total)
        }
        val sig = events.size * 1_000_003L + (events.lastOrNull()?.timestamp ?: 0L) * 31L + correct
        if (sig != perfSig) {
            perfSig = sig
            findViewById<AgentPerfView>(R.id.agentPerf).setData(points.toFloatArray())
        }
        val summary = findViewById<TextView>(R.id.perfSummary)
        summary.text = if (total == 0) {
            "No skips recorded yet \u2014 tap to open YouTube"
        } else {
            "${Math.round(correct * 100f / total)}% success \u00b7 $total ${skipsWord(total)}"
        }
        summary.setOnClickListener {
            if (total > 0) return@setOnClickListener
            val yt = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            if (yt != null) startActivity(yt)
            else Toast.makeText(this, "YouTube is not installed", Toast.LENGTH_SHORT).show()
        }
    }

    // Weekly milestone timeline under the graph
    private fun renderMilestones() {
        if (!::milestoneTimeline.isInitialized) return
        val week = Prefs.weekCount(this)
        val weekStart = Prefs.weekStart(this)
        val unlockedAt = Prefs.milestoneHistory(this)
            .filter { it.first >= weekStart }
            .associate { it.second to it.first }
        val df = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

        milestoneTimeline.removeAllViews()
        val next = Milestones.STEPS.firstOrNull { week < it }
        for ((i, m) in Milestones.STEPS.withIndex()) {
            val done = week >= m
            val isNext = m == next
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER_VERTICAL }
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    if (done) {
                        setColor(getColor(R.color.text_primary))
                    } else {
                        setColor(getColor(R.color.surface))
                        setStroke(dp(1), getColor(if (isNext) R.color.accent else R.color.divider))
                    }
                }
            }
            pill.addView(TextView(this).apply {
                text = if (done) "\u2713 $m" else "$m ads"
                textSize = 15f
                setTextColor(getColor(if (done) R.color.bg else R.color.text_primary))
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            })
            pill.addView(TextView(this).apply {
                text = if (done) {
                    unlockedAt[m]?.let { df.format(Date(it)) } ?: "done"
                } else {
                    "${m - week} to go"
                }
                textSize = 10f
                setPadding(0, dpSmall(2), 0, 0)
                setTextColor(getColor(if (done) R.color.bg else R.color.text_muted))
            })
            milestoneTimeline.addView(pill)
            // Connector: filled once both ends of this segment are reached
            if (i < Milestones.STEPS.size - 1) {
                val nextStep = Milestones.STEPS[i + 1]
                milestoneTimeline.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(2)).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        marginStart = dp(4)
                        marginEnd = dp(4)
                    }
                    setBackgroundColor(getColor(if (week >= nextStep) R.color.text_primary else R.color.divider))
                })
            }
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
        val week = Prefs.weekCount(this)
        cycleLabel.text = "$week ${skipsWord(week)} this week \u00b7 ${Prefs.todayCount(this)} today"
        val hourly = Prefs.getHourlyCounts(this, 24)
        val hourlyLabels = Array(24) { i ->
            val hour = (23 - i) % 24
            if (hour % 6 == 0) "${hour}h" else ""
        }
        hourlyChart.setData(hourly, hourlyLabels)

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
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dp(6), 0, dp(6))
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
        val skips = Prefs.appSkips(this)
        if (skips.isEmpty()) {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        val top = skips.entries.sortedByDescending { it.value }.take(5)
        val names = top.map { appLabel(it.key) }
        val counts = top.map { it.value }
        val sig = names.indices.joinToString("|") { "${names[it]}:${counts[it]}" }
        if (sig != breakdownSig) {
            breakdownSig = sig
            findViewById<AppBreakdownView>(R.id.appBreakdownGraph)
                .setData(names.toTypedArray(), counts.toIntArray())
        }
    }

    private fun accuracyText(): String {
        val (correct, total) = perfScore()
        return if (total == 0) "-" else "${Math.round(correct * 100f / total)}%"
    }

    private fun reportMissedAd() {
        val pkgs = (Prefs.appSkips(this).keys + Config.LEARN_APPS).distinct()
        val names = pkgs.map { appLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Which app missed an ad?")
            .setItems(names) { _, i ->
                val pkg = pkgs[i]
                val prev = Prefs.getRecentEvents(this, 200).firstOrNull { (it.pkg ?: Prefs.DEFAULT_PKG) == pkg }
                Prefs.recordEvent(
                    this, prev?.viewId, prev?.text ?: "Skip ad", prev?.contentDesc,
                    prev?.isCountdown ?: false, false, pkg
                )
                Prefs.labelEvent(this, 0, 2)
                Prefs.learnFromFeedback(this)
                refresh()
                populateTrain()
                Toast.makeText(this, "Agent will watch ${appLabel(pkg)} for this", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun reportWrongClick() {
        val events = Prefs.getRecentEvents(this, 8)
        if (events.isEmpty()) {
            Toast.makeText(this, "No recent actions to report", Toast.LENGTH_SHORT).show()
            return
        }
        val rows = events.map { e ->
            val app = e.pkg?.let { appLabel(it) } ?: "YouTube"
            val state = when (e.userLabel) {
                1 -> "\u2713 confirmed"
                0 -> "\u2717 marked wrong"
                2 -> "! missed ad"
                else -> (if (e.wasClicked) "clicked" else "detected") + " \u00b7 unverified"
            }
            "${dateFormat.format(Date(e.timestamp))}  \u00b7  $app  \u00b7  $state"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Which click was wrong?")
            .setItems(rows) { _, idx ->
                if (events[idx].userLabel == 0) {
                    Toast.makeText(this, "Already marked wrong", Toast.LENGTH_SHORT).show()
                    return@setItems
                }
                Prefs.labelEvent(this, idx, 0)
                Prefs.learnFromFeedback(this)
                refresh()
                populateTrain()
                Toast.makeText(this, "Agent won't repeat this", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

}
