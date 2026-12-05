package com.example.ytskipper

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var count: TextView
    private lateinit var hourlyChart: SkipChartView
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var lockSwitch: MaterialSwitch
    private lateinit var delaySlider: Slider
    private lateinit var delayValue: TextView
    private var built = false
    private var authAt = 0L
    private var authInProgress = false
    private val AUTH_WINDOW_MS = 60_000L
    private val dateFormat = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        ensureAuth()
    }

    override fun onResume() {
        super.onResume()
        if (built) { ensureAuth(); refresh(); populatePermissions(); populateTrain() }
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
        showSplash()


        count = findViewById(R.id.count)
        hourlyChart = findViewById(R.id.hourlyChart)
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
        val userIdInput = findViewById<EditText>(R.id.userIdInput)
        userIdInput.setText(Prefs.userId(this))
        findViewById<MaterialButton>(R.id.btnSaveUserId).setOnClickListener {
            Prefs.setUserId(this, userIdInput.text.toString())
            updateGreeting()
            Toast.makeText(this, "User ID saved", Toast.LENGTH_SHORT).show()
        }

        findViewById<MaterialButton>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<MaterialButton>(R.id.btnTrain).setOnClickListener { showTrainingDialog() }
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
        showPage(R.id.navHome)

        refresh()
        populateSecurity()
        populateApps()
        populateTrain()
        populatePermissions()

        if (!Prefs.onboarded(this)) window.decorView.post { onboarding() }
    }

    // First-run guide: what it does -> permission -> pick apps
    private fun onboarding() {
        AlertDialog.Builder(this)
            .setTitle("Welcome to AD SKIPPER")
            .setMessage("Skips ads for you automatically.\n\nNo internet. No tracking. Everything stays on your phone.")
            .setPositiveButton("Next") { _, _ -> onboardingPermission() }
            .setNegativeButton("Skip") { _, _ -> Prefs.setOnboarded(this, true) }
            .setCancelable(false)
            .show()
    }

    private fun onboardingPermission() {
        AlertDialog.Builder(this)
            .setTitle("2 of 3 · Allow access")
            .setMessage("AD SKIPPER needs Accessibility access to tap the Skip button for you. It only looks for skip buttons — your screen content never leaves the device.")
            .setPositiveButton("Enable now") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                onboardingApps()
            }
            .setNegativeButton("Later") { _, _ -> onboardingApps() }
            .setCancelable(false)
            .show()
    }

    private fun onboardingApps() {
        AlertDialog.Builder(this)
            .setTitle("3 of 3 · Choose apps")
            .setMessage("Pick where ads should be skipped. YouTube is already selected.")
            .setPositiveButton("Choose apps") { _, _ ->
                Prefs.setOnboarded(this, true)
                findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.navApps
            }
            .setNegativeButton("Done") { _, _ -> Prefs.setOnboarded(this, true) }
            .setCancelable(false)
            .show()
    }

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
    } catch (e: Exception) { pkg.substringAfterLast('.') }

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
            R.id.navTrain -> populateTrain()
            R.id.navSettings -> populatePermissions()
        }
        pages[navId]?.let { animateIn(it) }
    }

    private fun populateTrain() {
        val samples = Prefs.eventCount(this)
        findViewById<TextView>(R.id.trainSamples).text = samples.toString()
        findViewById<TextView>(R.id.trainAccuracy).text = accuracyText()
        findViewById<View>(R.id.trainEmpty).visibility = if (samples == 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnTrain).visibility = if (samples == 0) View.GONE else View.VISIBLE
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

    private fun refresh() {
        if (::count.isInitialized) count.text = Prefs.count(this).toString()
        updateCharts()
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

        val items = events.map { e ->
            val labelStr = when (e.userLabel) {
                1 -> "  correct"
                0 -> "  wrong"
                2 -> "  missed"
                else -> ""
            }
            val timeStr = dateFormat.format(Date(e.timestamp))
            val idStr = e.viewId ?: "text-match"
            val actionStr = if (e.wasClicked) "clicked" else "detected"
            val app = e.pkg?.let { appLabel(it) } ?: "YouTube"
            "$app - $timeStr - $actionStr\n$idStr${if (e.text != null) " \"${e.text}\"" else ""}$labelStr"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Review & train")
            .setItems(items) { _, idx -> showLabelDialog(events[idx], idx) }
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