package com.para.schedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.para.schedule.MainActivity
import com.para.schedule.ParaApplication
import com.para.schedule.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

class NextLessonWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val app = context.applicationContext as? ParaApplication ?: return
        CoroutineScope(Dispatchers.IO).launch {
            appWidgetIds.forEach { app.container.scheduleRepository.deleteWidgetConfig(it) }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in listOf(
                Intent.ACTION_DATE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED
            )
        ) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    WidgetUpdater.updateAllWidgets(context)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val WIDGET_TYPE = "NEXT_LESSON"

        suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? ParaApplication ?: return
            val prefs = app.container.preferencesRepository.getPreferencesOnce()
            val weeks = app.container.scheduleRepository.getWeeksForGroupOnce(prefs.selectedGroup)
            val data = WidgetDataBuilder.buildNextLesson(
                weeks = weeks,
                groupName = prefs.selectedGroup,
                today = LocalDate.now(),
                nowTime = LocalTime.now()
            )

            for (widgetId in appWidgetIds) {
                val config = app.container.scheduleRepository.getWidgetConfig(widgetId, WIDGET_TYPE)
                val palette = WidgetUpdater.resolveWidgetColors(context, config, prefs)
                val opts = manager.getAppWidgetOptions(widgetId)
                val minHeight = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)

                val views = RemoteViews(context.packageName, R.layout.widget_next_lesson)
                WidgetUpdater.applyRoundedBackground(views, R.id.widget_bg_image, palette)

                views.setTextViewText(R.id.widget_group_badge, data.groupName)
                views.setTextColor(R.id.widget_group_badge, palette.accentColor)

                views.setTextViewText(R.id.widget_subject_title, data.title)
                views.setTextColor(R.id.widget_subject_title, palette.primaryText)

                views.setTextViewText(R.id.widget_time_range, data.timeRange)
                views.setTextColor(R.id.widget_time_range, palette.secondaryText)

                views.setTextViewText(R.id.widget_day_label, data.dayLabel)
                views.setTextColor(R.id.widget_day_label, palette.secondaryText)
                views.setViewVisibility(R.id.widget_day_label, if (minHeight < 76) View.GONE else View.VISIBLE)

                views.setTextViewText(R.id.widget_status_label, data.statusLabel)
                views.setTextColor(
                    R.id.widget_status_label,
                    if (data.isOngoing) palette.accentColor else palette.secondaryText
                )

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_START_TAB, if (data.hasSchedule) "schedule" else "import")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pi = PendingIntent.getActivity(
                    context,
                    widgetId,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                manager.updateAppWidget(widgetId, views)
            }
        }
    }
}
