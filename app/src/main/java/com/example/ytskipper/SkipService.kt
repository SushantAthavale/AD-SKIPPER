package com.example.ytskipper

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.concurrent.atomic.AtomicLong

class SkipService : AccessibilityService() {

    companion object {
        const val TAG = "YTSkipper"
        const val MAX_CLICKS_PER_MINUTE = 8
        const val MAX_LABEL_LENGTH = 32
        const val JITTER_MS = 120L
        const val COUNTDOWN_MAX_SECONDS = 10
        const val COUNTDOWN_DEADLINE_MS = 15_000L
        const val ACTION_PAUSE = "com.example.ytskipper.action.PAUSE"
        const val ACTION_RESUME = "com.example.ytskipper.action.RESUME"
        const val ACTION_SNOOZE = "com.example.ytskipper.action.SNOOZE"
        const val ACTION_STOP = "com.example.ytskipper.action.STOP"
        const val ACTION_ALERT_MISS = "com.example.ytskipper.action.ALERT_MISS"
        const val ACTION_GUARD_SNOOZE = "com.example.ytskipper.action.GUARD_SNOOZE"
        const val ACTION_PAYMENT_PAUSE = "com.example.ytskipper.action.PAYMENT_PAUSE"
        const val ACTION_WRONG_TAP = "com.example.ytskipper.action.WRONG_TAP"
        const val UNDO_WINDOW_MS = 120_000L
        const val PAYMENT_ID = 907
        const val PAYMENT_PROMPT_ID = 908
        const val PAYMENT_CHANNEL = "payments_v1"
        const val EXTRA_PHRASE = "phrase"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_OPEN_PAY = "open_pay"
        val PAY_APPS = listOf(
            "com.google.android.apps.nbu.paisa.user",
            "com.google.android.apps.walletnfcrel"
        )

        fun isPayApp(pkg: String) = pkg in PAY_APPS

        fun payAppIntent(c: Context): Intent? {
            for (pkg in PAY_APPS) {
                val i = c.packageManager.getLaunchIntentForPackage(pkg) ?: continue
                return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            return null
        }
        const val ALERT_ID = 901
        const val ALERT_CHANNEL = "alerts_v2"
        const val ALERT_COOLDOWN_MS = 10 * 60 * 1000L
        const val MAX_ALERT_PHRASES = 30
        val ALERT_VIBRATION = longArrayOf(0, 300, 150, 300)
        const val STATUS_ID = 900
        const val STATUS_CHANNEL = "status"

        @Volatile private var instance: SkipService? = null

        fun isEnabled(c: Context): Boolean {
            val component = ComponentName(c, SkipService::class.java)
            if (c.packageManager.getComponentEnabledSetting(component) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED) return false
            val expected = "${c.packageName}/${SkipService::class.java.name}"
            val enabled = Settings.Secure.getString(
                c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.equals(expected, true) }
        }

        fun setComponentEnabled(c: Context, enabled: Boolean) {
            val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            c.packageManager.setComponentEnabledSetting(
                ComponentName(c, SkipService::class.java), state, PackageManager.DONT_KILL_APP
            )
        }

        /** Switches the accessibility service fully off. */
        fun turnOff(): Boolean {
            val s = instance ?: return false
            instance = null
            s.disableSelf()
            setComponentEnabled(s, false)
            SkipWidgetProvider.update(s)
            return true
        }
    }

    private data class Match(val node: AccessibilityNodeInfo, val close: Boolean)

    private var lastStatusEnabled: Boolean? = null
    private var lastSnoozeActive = false
    private var lastAlertCheck = 0L
    private var lastAlertFire = 0L
    private var safePkg: String? = null
    private var lastGuardQuiet = false
    private val protectedCache = HashMap<String, Boolean>()
    private fun isProtectedApp(pkg: String): Boolean {
        protectedCache[pkg]?.let { return it }
        var hit = Config.isSensitive(pkg)
        if (!hit) hit = try {
            Config.isSensitiveLabel(packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString())
        } catch (e: Exception) {
            false
        }
        if (protectedCache.size > 400) protectedCache.clear()
        protectedCache[pkg] = hit
        return hit
    }
    private val statusRefresh = Runnable { updateStatus() }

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
    private val closeViewIds = listOf(
        "close_ad",
        "close_ad_button",
        "ad_close",
        "ad_close_button",
        "interstitial_close",
        "dismiss_button",
        "x_button",
        "close_button",
        "btn_close",
        "iv_close",
        "close_icon",
    )
    private val closeWordPattern = Regex(
        "^\\s*(?:close|dismiss|exit)(?:\\s+(?:ad|ads|advert|advertisement|interstitial|promo|promotion|popup))*\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val closeSymbolPattern = Regex("^\\s*[xX×✕✖✗╳]\\s*$")

    override fun onCreate() {
        super.onCreate()
        handler.removeCallbacksAndMessages(null)
        pending = false
        createStatusChannel()
        createPaymentChannel()
        createAlertChannel()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        setComponentEnabled(this, true)
        Prefs.setEnabled(this, true)
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(PAYMENT_ID)
        nm.cancel(PAYMENT_PROMPT_ID)
        updateStatus()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                Prefs.setEnabled(this, false)
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
                turnOff()
            }
            ACTION_RESUME -> {
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
                Prefs.setEnabled(this, true)
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ALERT_ID)
                updateStatus()
            }
            ACTION_SNOOZE -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 15).coerceIn(1, 720)
                Prefs.setAlertSnooze(this, false)
                Prefs.setSnooze(this, System.currentTimeMillis() + minutes * 60_000L)
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ALERT_ID)
                updateStatus()
            }
            ACTION_STOP -> {
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
                Prefs.setEnabled(this, false)
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ALERT_ID)
                turnOff()
            }
            ACTION_ALERT_MISS -> {
                // "Not a warning": remember the phrase was a false alarm and resume
                intent.getStringExtra(EXTRA_PHRASE)?.let { Prefs.muteAlertPhrase(this, it) }
                Prefs.clearSnooze(this)
                Prefs.setAlertSnooze(this, false)
                Prefs.setEnabled(this, true)
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(ALERT_ID)
                updateStatus()
            }
            ACTION_GUARD_SNOOZE -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 0).coerceIn(0, 720)
                Prefs.setGuardSnoozeUntil(
                    this,
                    if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000L
                )
                updateStatus()
            }
            ACTION_PAYMENT_PAUSE -> pauseForPayments(intent.getBooleanExtra(EXTRA_OPEN_PAY, false))
            ACTION_WRONG_TAP -> undoLastClick()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun undoableLastClick(): Prefs.TrainEvent? {
        val e = Prefs.getRecentEvents(this, 1).firstOrNull() ?: return null
        if (!e.wasClicked || e.userLabel != -1) return null
        if (e.viewId == "ig_ad_swipe" || e.viewId == "wa_ad_swipe" || e.viewId == "ln_ad_swipe") return null
        return e.takeIf { System.currentTimeMillis() - it.timestamp <= UNDO_WINDOW_MS }
    }

    private fun undoLastClick() {
        if (undoableLastClick() == null) {
            Toast.makeText(this, "No recent tap to undo", Toast.LENGTH_SHORT).show()
            updateStatus()
            return
        }
        Prefs.labelEvent(this, 0, 0)
        Prefs.learnFromFeedback(this)
        Toast.makeText(this, "Marked wrong \u2014 agent won't repeat this", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun pauseForPayments(openPay: Boolean = false) {
        createStatusChannel()
        createPaymentChannel()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val details = Intent(this, ResumeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(
            this, 11, details,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pay = payAppIntent(this)
        val payPi = pay?.let {
            PendingIntent.getActivity(
                this, 13, it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, PAYMENT_CHANNEL)
        else Notification.Builder(this).setPriority(Notification.PRIORITY_HIGH)
        builder.setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFF3B30.toInt())
            .setContentTitle("AD SKIPPER paused for payments")
            .setContentText("Accessibility is fully off. Close Google Pay from recents, then reopen it to pay.")
            .setStyle(Notification.BigTextStyle().bigText(
                "Accessibility is fully off, so Google Pay and UPI apps no longer see AD SKIPPER.\n" +
                    "If Google Pay was already open, close it from recents and tap \"Open Google Pay\" to reopen it before paying.\n" +
                    "After paying, tap here \u2192 turn AD SKIPPER back on in Accessibility.\n" +
                    "Still blocked? Restart the phone once while Accessibility stays off, pay first, then turn it back on. Google's sideload policy cannot be bypassed."
            ))
            .setContentIntent(pi)
            .addAction(0, "Open Accessibility", pi)
            .setAutoCancel(true)
        if (payPi != null) builder.addAction(0, "Open Google Pay", payPi)
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) nm.notify(PAYMENT_ID, builder.build())
        nm.cancel(STATUS_ID)
        nm.cancel(PAYMENT_PROMPT_ID)
        Prefs.setEnabled(this, false)
        Prefs.clearSnooze(this)
        Prefs.setAlertSnooze(this, false)
        if (!turnOff()) disableSelf()
        if (openPay) pay?.let {
            runCatching { startActivity(it) }.onFailure { e ->
                Log.w(TAG, "pay relaunch failed", e)
            }
        }
    }

    private fun promptPaymentPause(pkg: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            "Banking app"
        }
        val pi = PendingIntent.getService(
            this, 12,
            Intent(this, SkipService::class.java).setAction(ACTION_PAYMENT_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, PAYMENT_CHANNEL)
        else Notification.Builder(this).setPriority(Notification.PRIORITY_HIGH)
        builder.setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFFF3B30.toInt())
            .setContentTitle("$app open \u00b7 pause before paying?")
            .setContentText("Tap to turn Accessibility fully off before paying. If $app still blocks, restart the phone once.")
            .setStyle(Notification.BigTextStyle().bigText(
                "Bank and UPI apps may block payments while a sideloaded Accessibility app is on.\n" +
                    "Tap \"Pause skipping\" before paying, then open the \"AD SKIPPER paused for payments\" notification after paying to turn it back on.\n" +
                    "Google Pay may still ask to uninstall unverified accessibility apps or need one phone restart; that is Google's sideload policy and cannot be bypassed.\n" +
                    "Auto-pause in payment apps is on by default in AD SKIPPER \u2192 Settings."
            ))
            .setContentIntent(pi)
            .addAction(0, "Pause skipping", pi)
            .setAutoCancel(true)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(PAYMENT_PROMPT_ID, builder.build())
    }

    private fun createPaymentChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(PAYMENT_CHANNEL) == null) {
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            nm.createNotificationChannel(
                NotificationChannel(PAYMENT_CHANNEL, "Payment app prompts", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        setShowBadge(false)
                        setSound(sound, attrs)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 200, 100, 200)
                        description = "Prompts to pause skipping before paying in bank or UPI apps"
                    }
            )
        }
    }

    private fun createStatusChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(STATUS_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(STATUS_CHANNEL, "Skip status", NotificationManager.IMPORTANCE_LOW)
                    .apply {
                        setShowBadge(false)
                        description = "Live skip status with snooze and resume controls"
                    }
            )
        }
    }

    // Persistent status line: live count, snooze shortcuts, resume when snoozed
    private fun updateStatus() {
        SkipWidgetProvider.update(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        handler.removeCallbacks(statusRefresh)
        val on = Prefs.enabled(this)
        val snoozed = Prefs.isSnoozed(this)
        val left = Prefs.snoozeMinutesLeft(this)
        lastStatusEnabled = on
        lastSnoozeActive = snoozed
        val week = Prefs.weekCount(this)
        val lifetime = Prefs.lifetime(this)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, STATUS_CHANNEL)
        else Notification.Builder(this)
        val alertMode = snoozed && Prefs.alertSnooze(this)
        val safeName = safePkg?.let {
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString()
            } catch (e: Exception) {
                "Banking app"
            }
        }
        val guardLeft = if (safeName != null) {
            val ms = Prefs.guardSnoozeUntil(this) - System.currentTimeMillis()
            if (ms > 0) ((ms + 59_999L) / 60_000L) else 0L
        } else 0L
        val guardQuiet = guardLeft > 0L
        lastGuardQuiet = guardQuiet
        builder.setSmallIcon(if (alertMode) R.drawable.ic_alert else R.drawable.ic_notify)
            .setColor(0xFFFF3B30.toInt())
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentTitle(
                when {
                    safeName != null -> "Standing by \u00b7 $safeName open"
                    snoozed -> "Snoozed \u00b7 ${left}m left"
                    on -> "Skipping on"
                    else -> "Skipping paused"
                }
            )
            .setContentText(
                when {
                    safeName != null && guardQuiet -> "Payment app open \u00b7 notices snoozed ${guardLeft}m"
                    safeName != null -> "Banking & payment apps \u00b7 idle here"
                    snoozed -> "$week this week \u00b7 resumes automatically"
                    on -> "$week this week \u00b7 $lifetime all-time"
                    else -> "Tap Resume to start again"
                }
            )
            .setStyle(Notification.BigTextStyle().bigText(
                when {
                    safeName != null && guardQuiet ->
                        "AD SKIPPER stays idle in $safeName. Notices from this app are snoozed for " +
                            "$guardLeft more minute${if (guardLeft == 1L) "" else "s"}."
                    safeName != null ->
                        "$safeName is a banking/payment app. AD SKIPPER never reads or taps anything there.\n" +
                            "If the app still warns about accessibility, you can switch AD SKIPPER off in Settings, " +
                            "or turn off \u201cPause in banking apps\u201d.\n" +
                            "Tap Snooze if this notice is noisy \u2014 AD SKIPPER still stays idle."
                    snoozed -> "Snoozed for $left more minute${if (left == 1) "" else "s"}.\nSkipping resumes automatically \u2014 tap Resume to end it now."
                    on -> "$week ads this week \u00b7 $lifetime all-time \u00b7 ${Prefs.learnedCount(this)} patterns learned\nSnooze for a while if you need a break."
                    else -> "Tap Resume to start again \u2014 your history is kept."
                }
            ))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (snoozed) {
            builder.addAction(0, "Resume now", actionIntent(ACTION_RESUME, 1, 0))
        } else if (safeName != null) {
            if (guardQuiet) {
                builder.addAction(0, "End snooze", actionIntent(ACTION_GUARD_SNOOZE, 9, 0))
            } else {
                builder.addAction(0, "Snooze 1h", actionIntent(ACTION_GUARD_SNOOZE, 7, 60))
                builder.addAction(0, "Snooze 4h", actionIntent(ACTION_GUARD_SNOOZE, 8, 240))
            }
        } else {
            val undoable = undoableLastClick()
            if (undoable != null) {
                builder.addAction(0, "Wrong tap", actionIntent(ACTION_WRONG_TAP, 10, 0))
                builder.addAction(0, "5m", actionIntent(ACTION_SNOOZE, 2, 5))
                builder.addAction(0, "1h", actionIntent(ACTION_SNOOZE, 4, 60))
                val undoLeft = undoable.timestamp + UNDO_WINDOW_MS - System.currentTimeMillis()
                handler.postDelayed(statusRefresh, undoLeft.coerceAtLeast(500) + 100)
            } else {
                builder.addAction(0, "5m", actionIntent(ACTION_SNOOZE, 2, 5))
                builder.addAction(0, "15m", actionIntent(ACTION_SNOOZE, 3, 15))
                builder.addAction(0, "1h", actionIntent(ACTION_SNOOZE, 4, 60))
            }
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(STATUS_ID, builder.build())
        if (snoozed) {
            val remaining = Prefs.snoozedUntil(this) - System.currentTimeMillis()
            handler.postDelayed(statusRefresh, remaining.coerceAtLeast(500) + 300)
        }
    }

    private fun actionIntent(action: String, requestCode: Int, minutes: Int): PendingIntent {
        val intent = Intent(this, SkipService::class.java).setAction(action)
        if (minutes > 0) intent.putExtra(EXTRA_MINUTES, minutes)
        return PendingIntent.getService(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createAlertChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(ALERT_CHANNEL) == null) {
            val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL, "Security alerts", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        setShowBadge(true)
                        description = "Sounds when another app warns about accessibility; the skipper stands down"
                        setSound(sound, attrs)
                        enableVibration(true)
                        vibrationPattern = ALERT_VIBRATION
                    }
            )
        }
    }

    // Agent training: other apps sometimes warn about accessibility. Stand down instead of arguing.
    private fun maybeStandDown(pkg: String, event: AccessibilityEvent) {
        if (pkg == packageName || pkg == "com.android.settings") return
        if (!Prefs.alertAutoSnooze(this)) return
        val now = System.currentTimeMillis()
        if (now - lastAlertCheck < 1500) return
        lastAlertCheck = now
        if (now - lastAlertFire < ALERT_COOLDOWN_MS) return
        val raw = buildString {
            event.text?.forEach { append(it).append(' ') }
            event.contentDescription?.let { append(it) }
        }
        // Normalize punctuation and spacing so "Screen-access" matches "screen access".
        // Whole-phrase matching keeps ordinary app text from tripping the brake.
        val hay = " " + raw.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        if (hay.length < 10) return
        val muted = Prefs.alertMuted(this)
        fun mutedPhrase(p: String) =
            p.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() in muted
        val phrase = Prefs.alertPhrases(this).firstOrNull { p ->
            val n = p.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
            n.isNotEmpty() && !mutedPhrase(p) && hay.contains(" $n ")
        } ?: learnWarning(hay, muted) ?: return
        lastAlertFire = now
        Prefs.bumpAlertHits(this)
        Prefs.bumpAlertApp(this, pkg)
        Prefs.setAlertSnooze(this, true)
        Prefs.setSnooze(this, now + 15 * 60_000L)
        showAlert(pkg, phrase)
        updateStatus()
    }

    // Additive: remember new accessibility-warning wording, so the brake also
    // fires when an app rewords or repeats the warning.
    private val warningCue = Regex("\\b(accessibility|screen access|screen reader)\\b")
    private val warningAct = Regex("\\b(turn off|disable|switch off|stop|warning|privacy|limited)\\b")

    private fun learnWarning(hay: String, muted: Set<String> = emptySet()): String? {
        if (hay.length !in 12..160) return null
        if (!warningCue.containsMatchIn(hay) || !warningAct.containsMatchIn(hay)) return null
        val list = Prefs.alertPhrases(this)
        val p = hay.trim()
        if (p in muted) return null
        if (list.any { it.contains(p) || p.contains(it) }) return null
        if (list.size >= MAX_ALERT_PHRASES) return null
        Prefs.setAlertPhrases(this, list + p)
        return p
    }

    private fun showAlert(pkg: String, phrase: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ALERT_CHANNEL)
        else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.ic_alert)
            .setLargeIcon(alertBitmap())
            .setColor(0xFFFF3B30.toInt())
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentTitle("Skipping paused for your safety")
            .setContentText("$app warned about accessibility \u00b7 snoozed 15m")
            .setStyle(Notification.BigTextStyle().bigText(
                "\u201c$phrase\u201d was detected in $app.\nAD SKIPPER stepped back for 15 minutes and will resume on its own. Pick a window."
            ))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 10,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setAutoCancel(true)
            .addAction(0, "5m", actionIntent(ACTION_SNOOZE, 2, 5))
            .addAction(0, "15m", actionIntent(ACTION_SNOOZE, 3, 15))
            .addAction(0, "Not a warning", PendingIntent.getService(
                this, 5,
                Intent(this, SkipService::class.java)
                    .setAction(ACTION_ALERT_MISS)
                    .putExtra(EXTRA_PHRASE, phrase),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            ))
        if (Build.VERSION.SDK_INT < 26) {
            builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                .setVibrate(ALERT_VIBRATION)
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ALERT_ID, builder.build())
    }

    private fun alertBitmap(): Bitmap {
        val size = (96 * resources.displayMetrics.density).toInt().coerceAtLeast(96)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val d = getDrawable(R.drawable.ic_alert_large) ?: return bmp
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        // The shade, framework dialogs and keyboards fire events while the banking
        // app is still foreground; never let those drop the guard or reach skip logic.
        if (safePkg != null && (pkg == "android" || pkg == "com.android.systemui" ||
                pkg == "com.android.shell" || pkg.contains("inputmethod") || pkg.contains("keyboard"))
        ) return
        // Banking / payment apps flag any accessibility service. Go idle there so
        // the skipper never reads or taps anything in those apps, but keep training
        // the security-alert brake on their warning wording.
        if (Prefs.safeGuard(this) && isProtectedApp(pkg)) {
            val quiet = System.currentTimeMillis() < Prefs.guardSnoozeUntil(this)
            val entered = safePkg != pkg
            if (entered || lastGuardQuiet != quiet) {
                safePkg = pkg
                lastGuardQuiet = quiet
                updateStatus()
            }
            if (entered && !quiet) {
                if (Prefs.autoPausePay(this)) {
                    pauseForPayments(isPayApp(pkg))
                    return
                }
                promptPaymentPause(pkg)
            }
            if (!quiet) maybeStandDown(pkg, event)
            return
        }
        if (safePkg != null) {
            safePkg = null
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(PAYMENT_PROMPT_ID)
            updateStatus()
        }
        val enabledNow = Prefs.enabled(this)
        val snoozedNow = Prefs.isSnoozed(this)
        if (lastStatusEnabled != enabledNow || lastSnoozeActive != snoozedNow) updateStatus()
        if (snoozedNow) return
        // Read text for the safety brake only in apps the user asked us to act in.
        // Ad-agent apps are handled by their own ad-only scanners.
        val userApps = Prefs.apps(this)
        val adAgent = pkg in WaAds.PKGS || pkg == InstaAds.PKG || Config.isLearnApp(pkg)
        if (!adAgent && pkg in userApps) maybeStandDown(pkg, event)
        if (pkg == InstaAds.PKG) {
            if (enabledNow) InstaAds.process(this)
            return
        }
        if (pkg in WaAds.PKGS) {
            if (enabledNow) WaAds.process(this)
            return
        }
        if (Config.isLearnApp(pkg)) {
            if (enabledNow) AdLearner.process(this)
            return
        }
        if (AdLearner.isLearnable(this, pkg)) {
            if (enabledNow) AdLearner.process(this)
        }
        if (pkg !in userApps) return
        if (pending || !enabledNow || rateLimited()) return

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return

        val match = findSkip(root, pkg) ?: return
        val skipNode = match.node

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
        val deadline = SystemClock.elapsedRealtime() + COUNTDOWN_DEADLINE_MS
        val attempt = object : Runnable {
            override fun run() {
                var retry = false
                try {
                    val r = rootInActiveWindow
                    val freshMatch = if (r != null && r.packageName?.toString() == pkg) findSkip(r, pkg) else null
                    val fresh = freshMatch?.node
                    if (fresh == null) {
                        Prefs.recordEvent(this@SkipService, viewId, text, contentDesc, isCountdown, false, pkg)
                        return
                    }
                    // Countdown-aware: if the button is still counting down, wait for it
                    // to reach zero instead of tapping early and silently missing.
                    val left = if (isCountdownButton(fresh)) parseCountdownSeconds(fresh) else null
                    if (left != null && left > 0 && SystemClock.elapsedRealtime() < deadline) {
                        val step = (left * 1000L).coerceAtMost(2000L) + (0..JITTER_MS).random()
                        handler.postDelayed(this, step)
                        retry = true
                        return
                    }
                    if (clickNode(fresh, pkg)) {
                        recentClicks.addLast(SystemClock.elapsedRealtime())
                        Prefs.addCount(this@SkipService)
                        Prefs.bumpAppSkip(this@SkipService, pkg)
                        val fid = fresh.viewIdResourceName?.let { it.substringAfterLast("/") }
                        val closed = freshMatch.close
                        if (!closed) {
                            Prefs.autoLearn(
                                this@SkipService, pkg, fid,
                                fresh.text?.toString() ?: fresh.contentDescription?.toString()
                            )
                        }
                        Prefs.recordEvent(
                            this@SkipService, fid, fresh.text?.toString(), fresh.contentDescription?.toString(),
                            isCountdown, true, pkg
                        )
                        updateStatus()
                        log("Clicked ${if (closed) "close" else "skip"} ($pkg, countdown=$isCountdown)")
                    } else {
                        // Detected but could not click - worth reviewing/training
                        Prefs.recordEvent(this@SkipService, viewId, text, contentDesc, isCountdown, false, pkg)
                    }
                } finally {
                    if (!retry) handler.postDelayed({ pending = false }, 700)
                }
            }
        }
        handler.postDelayed(attempt, wait)
    }

    private fun rateLimited(): Boolean {
        val now = SystemClock.elapsedRealtime()
        while (recentClicks.isNotEmpty() && now - recentClicks.first() > 60_000) recentClicks.removeFirst()
        return recentClicks.size >= MAX_CLICKS_PER_MINUTE
    }

    private fun isKnownSkip(node: AccessibilityNodeInfo, pkg: String): Boolean {
        val id = node.viewIdResourceName?.substringAfterLast("/")
        if (id != null && (id in baseSkipViewIds || id in Prefs.learnedFor(this, pkg))) return true
        val label = (node.text ?: node.contentDescription)?.toString()?.trim()?.lowercase()
            ?: return false
        if (label in Prefs.learnedLabelsFor(this, pkg)) return true
        // Seen working in >=2 skips somewhere: fast path for labels learned elsewhere
        return Prefs.globalLabelCount(this, label) >= 2
    }

    private fun isCountdownButton(node: AccessibilityNodeInfo): Boolean =
        parseCountdownSeconds(node) != null

    private fun parseCountdownSeconds(node: AccessibilityNodeInfo): Int? {
        val text = (node.text ?: node.contentDescription)?.toString().orEmpty().lowercase()
        if (text.isEmpty() || text.length > MAX_LABEL_LENGTH) return null
        val hasSkip = text.contains("skip") || Regex("\\bad\\b").containsMatchIn(text)
        if (!hasSkip) return null
        val m = Regex("skip[^0-9]{0,10}(\\d{1,2})").find(text)
            ?: Regex("(\\d{1,2})\\s*s(ec|econds?)?\\b").find(text)
            ?: Regex("\\((\\d{1,2})\\)").find(text)
        val n = m?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return n.takeIf { it in 1..COUNTDOWN_MAX_SECONDS }
    }

    private fun isSkipLabel(n: AccessibilityNodeInfo): Boolean {
        val t = n.text?.toString().orEmpty()
        val d = n.contentDescription?.toString().orEmpty()
        return skipPatterns.any { (t.length <= MAX_LABEL_LENGTH && it.matches(t)) ||
            (d.length <= MAX_LABEL_LENGTH && it.matches(d)) }
    }

    private fun findSkip(root: AccessibilityNodeInfo, pkg: String): Match? {
        val blocked = Prefs.blockedFor(this, pkg)
        // 1. Learned + base view IDs (most reliable)
        val ids = (Prefs.learnedFor(this, pkg).toList() + baseSkipViewIds).distinct()
        for (id in ids) {
            if (id in blocked) continue
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                ?.firstOrNull { it.isVisibleToUser && it.packageName?.toString() == pkg }
                ?.let { return Match(it, false) }
        }
        // 2. Labels learned from user feedback (works for any app)
        val blockedLabels = Prefs.blockedLabelsFor(this, pkg)
        for (lbl in Prefs.learnedLabelsFor(this, pkg)) {
            if (lbl in blockedLabels) continue
            root.findAccessibilityNodeInfosByText(lbl)
                ?.firstOrNull {
                    it.isVisibleToUser && !it.isPassword && it.packageName?.toString() == pkg &&
                        (it.text?.toString()?.trim()?.equals(lbl, true) == true ||
                            it.contentDescription?.toString()?.trim()?.equals(lbl, true) == true)
                }
                ?.let { return Match(it, false) }
        }
        // 2b. Global label library: labels that worked in other apps, most-used first.
        // Per-app labels above still take priority.
        for (lbl in Prefs.globalLabels(this)) {
            if (lbl in blockedLabels) continue
            root.findAccessibilityNodeInfosByText(lbl)
                ?.firstOrNull {
                    it.isVisibleToUser && !it.isPassword && it.packageName?.toString() == pkg &&
                        (it.text?.toString()?.trim()?.equals(lbl, true) == true ||
                            it.contentDescription?.toString()?.trim()?.equals(lbl, true) == true)
                }
                ?.let { return Match(it, false) }
        }
        // 3. Text / content-description based search
        for (pattern in listOf("Skip", "skip", "SKIP")) {
            root.findAccessibilityNodeInfosByText(pattern)
                ?.firstOrNull {
                    it.isVisibleToUser && !it.isPassword && it.packageName?.toString() == pkg &&
                        isSkipLabel(it) &&
                        it.viewIdResourceName?.substringAfterLast("/") !in blocked
                }
                ?.let { return Match(it, false) }
        }
        // 4. X / Close button on ad popups in selected apps
        findClose(root, pkg, blocked, blockedLabels)?.let { return Match(it, true) }
        return null
    }

    private fun findClose(
        root: AccessibilityNodeInfo,
        pkg: String,
        blocked: Set<String>,
        blockedLabels: Set<String>
    ): AccessibilityNodeInfo? {
        var candidate: AccessibilityNodeInfo? = null
        for (id in closeViewIds) {
            if (id in blocked) continue
            candidate = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                ?.firstOrNull { isCloseCandidate(it, pkg, blocked, blockedLabels) }
            if (candidate != null) break
        }
        if (candidate == null) {
            // findAccessibilityNodeInfosByText misses some WebView nodes (Chrome),
            // so walk the tree directly and check each node's text/description.
            val stack = ArrayDeque<AccessibilityNodeInfo>()
            stack.add(root)
            var seen = 0
            while (stack.isNotEmpty() && seen < 600) {
                val n = stack.removeFirst()
                seen++
                if (!n.isVisibleToUser || n.packageName?.toString() != pkg) continue
                if (isCloseCandidate(n, pkg, blocked, blockedLabels)) {
                    candidate = n
                    break
                }
                for (i in 0 until n.childCount) n.getChild(i)?.let { stack.addLast(it) }
            }
        }
        val c = candidate ?: return null
        return if (hasAdCue(root, c, pkg)) c else null
    }

    private fun isCloseCandidate(
        n: AccessibilityNodeInfo,
        pkg: String,
        blocked: Set<String>,
        blockedLabels: Set<String>
    ): Boolean {
        if (!n.isVisibleToUser || n.isPassword || n.isEditable) return false
        if (n.packageName?.toString() != pkg) return false
        val id = n.viewIdResourceName?.substringAfterLast("/")
        if (id != null && id in blocked) return false
        if (!clickableInTree(n, pkg)) return false
        val t = n.text?.toString()?.trim().orEmpty()
        val d = n.contentDescription?.toString()?.trim().orEmpty()
        if ((t.isNotEmpty() && t.lowercase() in blockedLabels) ||
            (d.isNotEmpty() && d.lowercase() in blockedLabels)
        ) return false
        val word = closeWordPattern.matches(t) || closeWordPattern.matches(d)
        val symbol = closeSymbolPattern.matches(t) || closeSymbolPattern.matches(d)
        if (!word && !symbol) return false
        if (word) return true
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        val dm = resources.displayMetrics
        if (r.width() <= 0 || r.height() <= 0) return false
        if (r.centerX() < dm.widthPixels * 0.5f) return false
        if (r.width() > dm.widthPixels * 0.35f || r.height() > dm.heightPixels * 0.2f) return false
        return true
    }

    private fun clickableInTree(node: AccessibilityNodeInfo, pkg: String): Boolean {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 4) {
            if (n.packageName?.toString() != pkg) return false
            if (n.isClickable && n.isEnabled) return true
            n = n.parent
            hops++
        }
        return false
    }

    private fun hasAdCue(root: AccessibilityNodeInfo, candidate: AccessibilityNodeInfo, pkg: String): Boolean {
        val own = listOfNotNull(
            candidate.text?.toString(),
            candidate.contentDescription?.toString(),
            candidate.viewIdResourceName
        ).joinToString(" ")
        if (AdLearner.isAdLabel(own) ||
            Regex("\\b(ad|ads|advert|advertisement|interstitial|promo|promotion|sponsored)\\b",
                RegexOption.IGNORE_CASE).containsMatchIn(own)
        ) return true
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < 800) {
            val n = stack.removeFirst()
            seen++
            if (!n.isVisibleToUser) continue
            if (n.packageName?.toString() == pkg && !n.isPassword &&
                (AdLearner.isAdLabel(n.text?.toString()) || AdLearner.isAdLabel(n.contentDescription?.toString()))
            ) return true
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
        return false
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

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        pending = false
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(STATUS_ID)
        nm.cancel(PAYMENT_PROMPT_ID)
        SkipWidgetProvider.update(this)
        super.onDestroy()
    }
}