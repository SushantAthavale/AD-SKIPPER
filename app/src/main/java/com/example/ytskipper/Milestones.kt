package com.example.ytskipper

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.Locale

object Milestones {
    val STEPS = intArrayOf(10, 50, 100, 500)
    private const val CHANNEL = "milestones"

    fun next(total: Int): Int? = STEPS.firstOrNull { total < it }

    // Agent's self-analysis, shown in the congrats window
    fun insight(c: Context): String {
        val hour = Prefs.peakHour(c)
        val test = if (Prefs.labeledCount(c) == 0) "untested"
        else "${Math.round(Prefs.getSuccessRate(c) * 100)}% accuracy"
        val learned = Prefs.learnedCount(c)
        val peak = if (hour == null) "no pattern yet"
        else String.format(Locale.US, "peak hour %02d:00", hour)
        return "Agent analysis: $peak · $test · $learned button patterns learned"
    }

    fun notifyIfHit(c: Context, total: Int) {
        if (total !in STEPS) return
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val text = when {
            total >= 500 -> "500 ads skipped. Legendary. The skip button fears you."
            total >= 100 -> "100 ads skipped. You just bought back an hour of your life."
            total >= 50 -> "50 ads skipped. Halfway to a hundred."
            else -> "First 10 ads skipped. The agent has your back."
        }

        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Milestones", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(c, CHANNEL) else Notification.Builder(c)
        val n = builder
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("$total ads skipped")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .build()
        nm.notify(1000 + total, n)
    }
}
