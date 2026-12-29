package com.example.mimiwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews

class MimiWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val mood = Mood.fromIndex(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_MOOD, 0)
        )
        appWidgetIds.forEach { updateWidget(context, appWidgetManager, it, mood) }
        scheduleTicks(context)
    }

    override fun onEnabled(context: Context) {
        scheduleTicks(context)
    }

    override fun onDisabled(context: Context) {
        cancelTicks(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_TICK) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextMood = Mood.next(prefs.getInt(KEY_MOOD, 0))
        prefs.edit().putInt(KEY_MOOD, nextMood.ordinal).apply()

        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, MimiWidgetProvider::class.java))
        ids.forEach { updateWidget(context, manager, it, nextMood) }
    }

    companion object {
        const val ACTION_TICK = "com.example.mimiwidget.ACTION_TICK"
        const val PREFS_NAME = "mimi_widget"
        const val KEY_MOOD = "mood_index"
        const val INTERVAL_MILLIS = 60_000L

        fun refreshWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, MimiWidgetProvider::class.java)
            )
            val mood = Mood.fromIndex(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_MOOD, 0)
            )
            ids.forEach { updateWidget(context, manager, it, mood) }
        }

        fun scheduleTicks(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MimiWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val alarmManager = context.getSystemService(AlarmManager::class.java)
            alarmManager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + INTERVAL_MILLIS,
                INTERVAL_MILLIS,
                tickPendingIntent(context)
            )
        }

        fun cancelTicks(context: Context) {
            context.getSystemService(AlarmManager::class.java)
                .cancel(tickPendingIntent(context))
        }

        private fun tickPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MimiWidgetProvider::class.java).setAction(ACTION_TICK)
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            mood: Mood
        ) {
            val views = RemoteViews(context.packageName, R.layout.mimi_widget)
            views.setImageViewBitmap(R.id.character_image, CharacterRenderer.render(context, mood))
            manager.updateAppWidget(widgetId, views)
        }
    }
}
