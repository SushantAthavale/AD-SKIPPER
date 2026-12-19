package com.example.ytskipper

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar

// Weekly local reminder to check the download page. The app has no internet
// permission: tapping the notification opens the releases page in the browser.
class UpdateReminder : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            if (Prefs.updateReminder(c)) schedule(c, true)
            return
        }
        if (!Prefs.updateReminder(c)) return
        notify(c)
    }

    companion object {
        private const val CHANNEL = "update_reminder"
        private const val ID = 906
        private const val PI_ALARM = 907
        private const val PI_OPEN = 908
        private const val WEEK = 7L * 24 * 60 * 60 * 1000

        fun schedule(c: Context, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && Prefs.updateReminderNext(c) > now) return
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 7)
                set(Calendar.HOUR_OF_DAY, 10)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val pi = PendingIntent.getBroadcast(
                c, PI_ALARM, Intent(c, UpdateReminder::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.timeInMillis, WEEK, pi)
            Prefs.setUpdateReminderNext(c, cal.timeInMillis)
        }

        fun cancel(c: Context) {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(
                PendingIntent.getBroadcast(
                    c, PI_ALARM, Intent(c, UpdateReminder::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID)
            Prefs.setUpdateReminderNext(c, 0L)
        }

        private fun notify(c: Context) {
            if (Build.VERSION.SDK_INT >= 33 &&
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Update reminders", NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { description = "Weekly reminder to check the download page for a newer version" }
                )
            }
            val open = PendingIntent.getActivity(
                c, PI_OPEN,
                Intent(Intent.ACTION_VIEW, Uri.parse(c.getString(R.string.update_url)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = "A newer version may be available. Tap to open the download page in your browser " +
                "(v${BuildConfig.VERSION_NAME} installed). AD SKIPPER itself has no internet access."
            val b = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(0xFFFF3B30.toInt())
                .setContentTitle("AD SKIPPER update reminder")
                .setContentText("A newer version may be available")
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
            nm.notify(ID, b.build())
        }
    }
}
