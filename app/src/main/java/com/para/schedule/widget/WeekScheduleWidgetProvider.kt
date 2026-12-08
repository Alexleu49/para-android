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

class WeekScheduleWidgetProvider : AppWidgetProvider() {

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
        const val WIDGET_TYPE = "WEEK_SCHEDULE"

        private val dayBoxes = listOf(
            Triple(R.id.week_day_1, R.id.week_day_1_title, R.id.week_day_1_body),
            Triple(R.id.week_day_2, R.id.week_day_2_title, R.id.week_day_2_body),
            Triple(R.id.week_day_3, R.id.week_day_3_title, R.id.week_day_3_body),
            Triple(R.id.week_day_4, R.id.week_day_4_title, R.id.week_day_4_body),
            Triple(R.id.week_day_5, R.id.week_day_5_title, R.id.week_day_5_body),
            Triple(R.id.week_day_6, R.id.week_day_6_title, R.id.week_day_6_body)
        )

        suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? ParaApplication ?: return
            val prefs = app.container.preferencesRepository.getPreferencesOnce()
            val weeks = app.container.scheduleRepository.getWeeksForGroupOnce(prefs.selectedGroup)
            val data = WidgetDataBuilder.buildWeekSchedule(
                weeks = weeks,
                groupName = prefs.selectedGroup,
                today = LocalDate.now(),
                nowTime = LocalTime.now()
            )

            for (widgetId in appWidgetIds) {
                val config = app.container.scheduleRepository.getWidgetConfig(widgetId, WIDGET_TYPE)
                val palette = WidgetUpdater.resolveWidgetColors(context, config, prefs)
                val opts = manager.getAppWidgetOptions(widgetId)
                val minWidth = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260)
                val minHeight = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 240)
                val maxSubjectsPerDay = if (minHeight < 210) 3 else 5

                val views = RemoteViews(context.packageName, R.layout.widget_week_schedule)
                WidgetUpdater.applyRoundedBackground(views, R.id.widget_bg_image, palette)

                views.setTextViewText(R.id.widget_week_title, "${data.groupName} • ${data.weekLabel}")
                views.setTextColor(R.id.widget_week_title, palette.primaryText)

                views.setTextViewText(R.id.widget_week_dates, data.dateRangeLabel)
                views.setTextColor(R.id.widget_week_dates, palette.secondaryText)

                if (!data.hasSchedule || data.days.isEmpty()) {
                    views.setViewVisibility(R.id.widget_week_empty, View.VISIBLE)
                    views.setTextViewText(R.id.widget_week_empty, "Загрузите расписание недели")
                    views.setTextColor(R.id.widget_week_empty, palette.secondaryText)
                    dayBoxes.forEach { (box, _, _) -> views.setViewVisibility(box, View.GONE) }
                } else {
                    views.setViewVisibility(R.id.widget_week_empty, View.GONE)
                    dayBoxes.forEachIndexed { idx, (boxId, titleId, bodyId) ->
                        val dayCol = data.days.getOrNull(idx)
                        if (dayCol != null) {
                            views.setViewVisibility(boxId, View.VISIBLE)
                            views.setTextViewText(titleId, "${dayCol.shortDay} ${dayCol.dayNumber}")
                            views.setTextColor(
                                titleId,
                                if (dayCol.isToday) palette.accentColor else palette.primaryText
                            )
                            views.setInt(
                                boxId,
                                "setBackgroundColor",
                                if (dayCol.isToday) palette.ongoingBg else 0x00000000
                            )

                            val compactLines = if (dayCol.lessons.isEmpty()) {
                                "—"
                            } else {
                                val shown = dayCol.lessons.take(maxSubjectsPerDay).joinToString("\n") { l ->
                                    val prefix = if (minWidth >= 280) "${l.pairNumber}. " else ""
                                    prefix + l.displaySubject
                                }
                                if (dayCol.lessons.size > maxSubjectsPerDay) {
                                    "$shown\n+${dayCol.lessons.size - maxSubjectsPerDay}"
                                } else {
                                    shown
                                }
                            }
                            views.setTextViewText(bodyId, compactLines)
                            views.setTextColor(bodyId, palette.secondaryText)
                        } else {
                            views.setViewVisibility(boxId, View.GONE)
                        }
                    }
                }

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_START_TAB, if (data.hasSchedule) "schedule" else "import")
                    putExtra(MainActivity.EXTRA_OPEN_WEEK_MODE, true)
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
