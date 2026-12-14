package com.example.ytskipper

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar

class WeeklySummary : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            schedule(c)
            return
        }
        notifySummary(c)
    }

    companion object {
        private const val CHANNEL = "weekly_summary"
        private const val ID = 902
        private const val WEEK = 7L * 24 * 60 * 60 * 1000

        fun schedule(c: Context) {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val cal = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            while (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 7)
            val pi = PendingIntent.getBroadcast(
                c, 903, Intent(c, WeeklySummary::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.timeInMillis, WEEK, pi)
        }

        private fun notifySummary(c: Context) {
            val start = Prefs.weekStart(c)
            val n = Prefs.countBetween(c, start - WEEK, start)
            if (n <= 0) return
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Weekly summary", NotificationManager.IMPORTANCE_LOW)
                )
            }
            val open = PendingIntent.getActivity(
                c, 904, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val share = PendingIntent.getActivity(
                c, 905,
                Intent(c, MainActivity::class.java).putExtra(MainActivity.EXTRA_SHARE_CARD, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val mins = maxOf(1, n * 4L / 60)
            val ads = if (n == 1) "1 ad" else "$n ads"
            val text = "You skipped $ads last week - about $mins min saved."
            val b = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_summary)
                .setContentTitle("Weekly recap")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(0, "Share card", share)
                .setAutoCancel(true)
            nm.notify(ID, b.build())
        }
    }
}
