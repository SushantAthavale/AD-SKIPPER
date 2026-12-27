package com.example.ytskipper

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class SkipWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views(context))
    }

    companion object {
        fun update(c: Context) {
            val mgr = AppWidgetManager.getInstance(c) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(c, SkipWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val rv = views(c)
            for (id in ids) mgr.updateAppWidget(id, rv)
        }

        private fun views(c: Context): RemoteViews {
            val rv = RemoteViews(c.packageName, R.layout.widget_skip)
            val enabled = Prefs.enabled(c) && SkipService.isEnabled(c)
            val snoozed = enabled && Prefs.isSnoozed(c)
            rv.setTextViewText(R.id.widgetCount, Prefs.lifetime(c).toString())
            rv.setTextViewText(R.id.widgetWeek, Prefs.weekCount(c).toString())
            rv.setTextViewText(
                R.id.widgetStatus,
                "\u00b7 " + when {
                    snoozed -> "Snoozed ${Prefs.snoozeMinutesLeft(c)}m"
                    enabled -> "Skipping on"
                    else -> "Paused"
                }
            )
            rv.setTextColor(
                R.id.widgetStatus,
                c.getColor(if (enabled && !snoozed) R.color.good else if (snoozed) R.color.warn else R.color.text_muted)
            )
            val open = PendingIntent.getActivity(
                c, 40,
                Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.widgetRoot, open)
            val action: PendingIntent
            val actionText: String
            if (enabled) {
                val resume = snoozed
                actionText = if (resume) "Resume" else "Pause"
                action = PendingIntent.getService(
                    c, if (resume) 42 else 41,
                    Intent(c, SkipService::class.java)
                        .setAction(if (resume) SkipService.ACTION_RESUME else SkipService.ACTION_PAUSE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                actionText = "Resume"
                action = PendingIntent.getActivity(
                    c, 43,
                    Intent(c, ResumeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            rv.setTextViewText(R.id.widgetAction, actionText)
            rv.setOnClickPendingIntent(R.id.widgetAction, action)
            return rv
        }
    }
}
