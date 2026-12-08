package com.para.schedule.widget

import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.logic.ScheduleStatusCalculator
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.LessonStatus
import com.para.schedule.domain.model.ScheduleWeekModel
import java.time.LocalDate
import java.time.LocalTime

data class NextLessonWidgetData(
    val hasSchedule: Boolean,
    val groupName: String,
    val title: String,
    val timeRange: String,
    val dayLabel: String,
    val statusLabel: String,
    val isOngoing: Boolean,
    val accentHex: String?
)

data class DayScheduleWidgetData(
    val hasSchedule: Boolean,
    val groupName: String,
    val dateLabel: String,
    val lessons: List<LessonItem>,
    val emptyMessage: String
)

data class WeekScheduleDayColumn(
    val date: LocalDate,
    val shortDay: String,
    val dayNumber: String,
    val isToday: Boolean,
    val lessons: List<LessonItem>
)

data class WeekScheduleWidgetData(
    val hasSchedule: Boolean,
    val groupName: String,
    val weekLabel: String,
    val dateRangeLabel: String,
    val days: List<WeekScheduleDayColumn>
)

object WidgetDataBuilder {

    fun buildNextLesson(
        weeks: List<ScheduleWeekModel>,
        groupName: String,
        today: LocalDate,
        nowTime: LocalTime
    ): NextLessonWidgetData {
        val activeWeek = ScheduleStatusCalculator.resolveActiveWeek(weeks, today)
            ?: return NextLessonWidgetData(
                hasSchedule = false,
                groupName = groupName,
                title = "Нет расписания",
                timeRange = "Нажмите для импорта",
                dayLabel = DateTimeParser.formatDayWithDateRussian(today),
                statusLabel = "Данные не загружены",
                isOngoing = false,
                accentHex = null
            )

        val summary = ScheduleStatusCalculator.computeDaySummary(activeWeek, today, today, nowTime)
        val current = summary.currentLesson
        if (current != null) {
            return NextLessonWidgetData(
                hasSchedule = true,
                groupName = activeWeek.groupName,
                title = current.displaySubject,
                timeRange = DateTimeParser.formatTimeRange(current.startTime, current.endTime),
                dayLabel = "Сегодня • ${DateTimeParser.formatDateRussian(today)}",
                statusLabel = "Идёт сейчас (осталось ${summary.minutesRemaining ?: 0} мин)",
                isOngoing = true,
                accentHex = current.cellColorHex
            )
        }

        val nextToday = summary.nextLesson
        if (nextToday != null) {
            return NextLessonWidgetData(
                hasSchedule = true,
                groupName = activeWeek.groupName,
                title = nextToday.displaySubject,
                timeRange = DateTimeParser.formatTimeRange(nextToday.startTime, nextToday.endTime),
                dayLabel = "Сегодня • ${DateTimeParser.formatDateRussian(today)}",
                statusLabel = "Через ${summary.minutesUntilNext ?: 0} мин",
                isOngoing = false,
                accentHex = nextToday.cellColorHex
            )
        }

        // Look ahead for the next scheduled lesson on future dates
        val futureLesson = activeWeek.lessons
            .filter { it.date.isAfter(today) }
            .sortedWith(compareBy<LessonItem> { it.date }.thenBy { it.startTime })
            .firstOrNull()

        return if (futureLesson != null) {
            NextLessonWidgetData(
                hasSchedule = true,
                groupName = activeWeek.groupName,
                title = futureLesson.displaySubject,
                timeRange = DateTimeParser.formatTimeRange(futureLesson.startTime, futureLesson.endTime),
                dayLabel = DateTimeParser.formatDayWithDateRussian(futureLesson.date),
                statusLabel = if (summary.allFinishedForToday) "На сегодня пары закончились" else "Ближайшая пара",
                isOngoing = false,
                accentHex = futureLesson.cellColorHex
            )
        } else {
            NextLessonWidgetData(
                hasSchedule = true,
                groupName = activeWeek.groupName,
                title = if (summary.allFinishedForToday) "Пары закончились" else "Занятий нет",
                timeRange = "Свободное время",
                dayLabel = DateTimeParser.formatDayWithDateRussian(today),
                statusLabel = "На сегодня пары закончились",
                isOngoing = false,
                accentHex = null
            )
        }
    }

    fun buildDaySchedule(
        weeks: List<ScheduleWeekModel>,
        groupName: String,
        today: LocalDate,
        nowTime: LocalTime,
        showCompleted: Boolean,
        autoAdvanceNextDay: Boolean
    ): DayScheduleWidgetData {
        val activeWeek = ScheduleStatusCalculator.resolveActiveWeek(weeks, today)
            ?: return DayScheduleWidgetData(
                hasSchedule = false,
                groupName = groupName,
                dateLabel = DateTimeParser.formatDayWithDateRussian(today),
                lessons = emptyList(),
                emptyMessage = "Загрузите фото расписания в приложении Para"
            )

        val targetDate = ScheduleStatusCalculator.resolveWidgetTargetDate(
            week = activeWeek,
            today = today,
            nowTime = nowTime,
            autoAdvanceNextDay = autoAdvanceNextDay
        )

        val enriched = ScheduleStatusCalculator.enrichLessonsWithStatus(
            lessons = activeWeek.lessons.filter { it.date == targetDate },
            nowDate = today,
            nowTime = nowTime
        ).let { list ->
            if (showCompleted) list else list.filter { it.status != LessonStatus.COMPLETED }
        }

        val prefix = if (targetDate == today) "" else "Следующий день: "
        return DayScheduleWidgetData(
            hasSchedule = true,
            groupName = activeWeek.groupName,
            dateLabel = prefix + DateTimeParser.formatDayWithDateRussian(targetDate),
            lessons = enriched,
            emptyMessage = if (targetDate == today) {
                "На сегодня занятий нет"
            } else {
                "Занятий нет"
            }
        )
    }

    fun buildWeekSchedule(
        weeks: List<ScheduleWeekModel>,
        groupName: String,
        today: LocalDate,
        nowTime: LocalTime
    ): WeekScheduleWidgetData {
        val activeWeek = ScheduleStatusCalculator.resolveActiveWeek(weeks, today)
            ?: return WeekScheduleWidgetData(
                hasSchedule = false,
                groupName = groupName,
                weekLabel = "Неделя не загружена",
                dateRangeLabel = "Нажмите для импорта",
                days = emptyList()
            )

        val enriched = ScheduleStatusCalculator.enrichLessonsWithStatus(
            lessons = activeWeek.lessons,
            nowDate = today,
            nowTime = nowTime
        )
        val byDate = enriched.groupBy { it.date }
        val dates = if (byDate.isNotEmpty()) {
            val minD = minOf(activeWeek.startDate, byDate.keys.min())
            val maxD = maxOf(activeWeek.endDate, byDate.keys.max())
            generateSequence(minD) { d -> if (d < maxD) d.plusDays(1) else null }.toList()
        } else {
            (0L..5L).map { activeWeek.startDate.plusDays(it) }
        }

        val columns = dates.map { date ->
            WeekScheduleDayColumn(
                date = date,
                shortDay = DateTimeParser.shortDayName(date.dayOfWeek),
                dayNumber = date.dayOfMonth.toString(),
                isToday = date == today,
                lessons = byDate[date].orEmpty()
            )
        }

        return WeekScheduleWidgetData(
            hasSchedule = true,
            groupName = activeWeek.groupName,
            weekLabel = "${activeWeek.weekNumber}-я неделя",
            dateRangeLabel = DateTimeParser.formatDateRange(activeWeek.startDate, activeWeek.endDate),
            days = columns
        )
    }
}
