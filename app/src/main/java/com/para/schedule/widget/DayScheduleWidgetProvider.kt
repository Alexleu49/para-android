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
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.model.LessonStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

class DayScheduleWidgetProvider : AppWidgetProvider() {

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
        const val WIDGET_TYPE = "DAY_SCHEDULE"

        private val rowIds = listOf(
            Triple(R.id.day_row_1, R.id.day_row_1_time, R.id.day_row_1_subj),
            Triple(R.id.day_row_2, R.id.day_row_2_time, R.id.day_row_2_subj),
            Triple(R.id.day_row_3, R.id.day_row_3_time, R.id.day_row_3_subj),
            Triple(R.id.day_row_4, R.id.day_row_4_time, R.id.day_row_4_subj),
            Triple(R.id.day_row_5, R.id.day_row_5_time, R.id.day_row_5_subj),
            Triple(R.id.day_row_6, R.id.day_row_6_time, R.id.day_row_6_subj),
            Triple(R.id.day_row_7, R.id.day_row_7_time, R.id.day_row_7_subj)
        )

        suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? ParaApplication ?: return
            val prefs = app.container.preferencesRepository.getPreferencesOnce()
            val weeks = app.container.scheduleRepository.getWeeksForGroupOnce(prefs.selectedGroup)

            for (widgetId in appWidgetIds) {
                val config = app.container.scheduleRepository.getWidgetConfig(widgetId, WIDGET_TYPE)
                val palette = WidgetUpdater.resolveWidgetColors(context, config, prefs)
                val data = WidgetDataBuilder.buildDaySchedule(
                    weeks = weeks,
                    groupName = prefs.selectedGroup,
                    today = LocalDate.now(),
                    nowTime = LocalTime.now(),
                    showCompleted = config.showCompleted,
                    autoAdvanceNextDay = config.autoAdvanceNextDay
                )

                val opts = manager.getAppWidgetOptions(widgetId)
                val minHeight = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 220)
                val maxVisibleRows = when {
                    minHeight < 150 -> 3
                    minHeight < 210 -> 5
                    else -> 7
                }

                val views = RemoteViews(context.packageName, R.layout.widget_day_schedule)
                WidgetUpdater.applyRoundedBackground(views, R.id.widget_bg_image, palette)

                views.setTextViewText(R.id.widget_day_date, data.dateLabel)
                views.setTextColor(R.id.widget_day_date, palette.primaryText)

                views.setTextViewText(R.id.widget_day_group, data.groupName)
                views.setTextColor(R.id.widget_day_group, palette.accentColor)

                if (data.lessons.isEmpty()) {
                    views.setViewVisibility(R.id.widget_day_empty, View.VISIBLE)
                    views.setTextViewText(R.id.widget_day_empty, data.emptyMessage)
                    views.setTextColor(R.id.widget_day_empty, palette.secondaryText)
                    rowIds.forEach { (container, _, _) -> views.setViewVisibility(container, View.GONE) }
                } else {
                    views.setViewVisibility(R.id.widget_day_empty, View.GONE)
                    rowIds.forEachIndexed { idx, (containerId, timeId, subjId) ->
                        if (idx < maxVisibleRows && idx < data.lessons.size) {
                            val lesson = data.lessons[idx]
                            views.setViewVisibility(containerId, View.VISIBLE)
                            views.setTextViewText(
                                timeId,
                                DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime)
                            )
                            views.setTextViewText(subjId, lesson.displaySubject)

                            when (lesson.status) {
                                LessonStatus.ONGOING -> {
                                    views.setInt(containerId, "setBackgroundColor", palette.ongoingBg)
                                    views.setTextColor(timeId, palette.accentColor)
                                    views.setTextColor(subjId, palette.accentColor)
                                }
                                LessonStatus.COMPLETED -> {
                                    views.setInt(containerId, "setBackgroundColor", 0x00000000)
                                    views.setTextColor(timeId, palette.mutedText)
                                    views.setTextColor(subjId, palette.mutedText)
                                }
                                LessonStatus.UPCOMING -> {
                                    views.setInt(containerId, "setBackgroundColor", 0x00000000)
                                    views.setTextColor(timeId, palette.secondaryText)
                                    views.setTextColor(subjId, palette.primaryText)
                                }
                            }
                        } else {
                            views.setViewVisibility(containerId, View.GONE)
                        }
                    }
                }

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
