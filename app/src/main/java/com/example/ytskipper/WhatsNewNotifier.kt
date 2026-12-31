package com.example.ytskipper

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat

// One-time local alert after the app updates. No network: it announces the
// version already installed and opens the Updates page.
object WhatsNewNotifier {
    private const val CHANNEL = "whats_new"
    private const val ID = 905
    private const val PI_OPEN = 909

    fun notify(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "New version alerts", NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { description = "One-time alert after AD SKIPPER updates" }
                )
            }
            val open = PendingIntent.getActivity(
                c, PI_OPEN,
                Intent(c, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN_UPDATES, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val summary = ReleaseNotes.features.joinToString(", ") { it.title }
            val text = "v${ReleaseNotes.VERSION} is installed.\n\n" +
                ReleaseNotes.features.joinToString("\n") { "\u2022 ${it.title} \u2014 ${it.detail}" }
            val b = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(0xFFFF3B30.toInt())
                .setContentTitle("AD SKIPPER v${ReleaseNotes.VERSION} is ready")
                .setContentText("New: $summary")
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
            nm.notify(ID, b.build())
            true
        } catch (e: Exception) {
            false
        }
    }
}
