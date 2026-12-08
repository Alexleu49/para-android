package com.para.schedule.domain.logic

import com.para.schedule.domain.model.DayBannerSummary
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.LessonStatus
import com.para.schedule.domain.model.ScheduleWeekModel
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

object ScheduleStatusCalculator {

    fun resolveActiveWeek(
        weeks: List<ScheduleWeekModel>,
        today: LocalDate
    ): ScheduleWeekModel? {
        if (weeks.isEmpty()) return null

        // 1. Exact calendar match: today is inside [startDate..endDate]
        weeks.firstOrNull { !today.isBefore(it.startDate) && !today.isAfter(it.endDate) }
            ?.let { return it }

        // 2. If between weeks (e.g. Sunday), prefer the nearest upcoming week starting within 3 days
        val upcoming = weeks
            .filter { it.startDate.isAfter(today) }
            .minByOrNull { it.startDate }
        if (upcoming != null && Duration.between(today.atStartOfDay(), upcoming.startDate.atStartOfDay()).toDays() <= 3) {
            return upcoming
        }

        // 3. Otherwise pick the week whose midpoint is closest to today
        return weeks.minByOrNull { week ->
            abs(Duration.between(today.atStartOfDay(), week.startDate.atStartOfDay()).toDays())
        }
    }

    fun computeLessonStatus(
        lessonDate: LocalDate,
        startTime: LocalTime,
        endTime: LocalTime,
        nowDate: LocalDate,
        nowTime: LocalTime
    ): Pair<LessonStatus, Float> {
        return when {
            lessonDate.isBefore(nowDate) -> LessonStatus.COMPLETED to 1f
            lessonDate.isAfter(nowDate) -> LessonStatus.UPCOMING to 0f
            !nowTime.isBefore(endTime) -> LessonStatus.COMPLETED to 1f
            nowTime.isBefore(startTime) -> LessonStatus.UPCOMING to 0f
            else -> {
                val totalSeconds = Duration.between(startTime, endTime).seconds.coerceAtLeast(1)
                val elapsedSeconds = Duration.between(startTime, nowTime).seconds.coerceIn(0, totalSeconds)
                LessonStatus.ONGOING to (elapsedSeconds.toFloat() / totalSeconds.toFloat())
            }
        }
    }

    fun enrichLessonsWithStatus(
        lessons: List<LessonItem>,
        nowDate: LocalDate,
        nowTime: LocalTime
    ): List<LessonItem> {
        return lessons
            .sortedWith(compareBy<LessonItem> { it.date }.thenBy { it.startTime }.thenBy { it.pairNumber })
            .map { lesson ->
                val (status, progress) = computeLessonStatus(
                    lessonDate = lesson.date,
                    startTime = lesson.startTime,
                    endTime = lesson.endTime,
                    nowDate = nowDate,
                    nowTime = nowTime
                )
                lesson.copy(status = status, progressFraction = progress)
            }
    }

    fun computeDaySummary(
        week: ScheduleWeekModel?,
        selectedDate: LocalDate,
        nowDate: LocalDate,
        nowTime: LocalTime
    ): DayBannerSummary {
        if (week == null) {
            return DayBannerSummary(
                currentLesson = null,
                minutesRemaining = null,
                nextLesson = null,
                minutesUntilNext = null,
                allFinishedForToday = false,
                hasScheduleForWeek = false,
                hasLessonsOnSelectedDay = false
            )
        }

        val todayLessons = enrichLessonsWithStatus(
            week.lessons.filter { it.date == nowDate },
            nowDate,
            nowTime
        )
        val selectedDayHasLessons = week.lessons.any { it.date == selectedDate }

        val current = todayLessons.firstOrNull { it.status == LessonStatus.ONGOING }
        val next = todayLessons.firstOrNull { it.status == LessonStatus.UPCOMING }

        val remainingMinutes = current?.let {
            Duration.between(nowTime, it.endTime).toMinutes().coerceAtLeast(0)
        }
        val minutesUntilNext = next?.let {
            Duration.between(nowTime, it.startTime).toMinutes().coerceAtLeast(0)
        }

        val allFinishedToday = todayLessons.isNotEmpty() &&
            current == null &&
            next == null &&
            todayLessons.all { it.status == LessonStatus.COMPLETED }

        return DayBannerSummary(
            currentLesson = current,
            minutesRemaining = remainingMinutes,
            nextLesson = next,
            minutesUntilNext = minutesUntilNext,
            allFinishedForToday = allFinishedToday,
            hasScheduleForWeek = true,
            hasLessonsOnSelectedDay = selectedDayHasLessons
        )
    }

    /**
     * Resolves which date should be displayed by Day Widget when autoAdvanceNextDay is enabled
     * and all lessons on today's date have already ended.
     */
    fun resolveWidgetTargetDate(
        week: ScheduleWeekModel?,
        today: LocalDate,
        nowTime: LocalTime,
        autoAdvanceNextDay: Boolean
    ): LocalDate {
        if (week == null) return today
        val todayLessons = enrichLessonsWithStatus(
            week.lessons.filter { it.date == today },
            today,
            nowTime
        )
        val todayFinished = todayLessons.isNotEmpty() && todayLessons.all { it.status == LessonStatus.COMPLETED }
        if (!autoAdvanceNextDay || !todayFinished) {
            return today
        }
        return week.lessons
            .map { it.date }
            .filter { it.isAfter(today) }
            .minOrNull()
            ?: today
    }
}
