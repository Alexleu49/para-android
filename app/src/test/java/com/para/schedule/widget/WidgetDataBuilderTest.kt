package com.para.schedule.widget

import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.ScheduleWeekModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class WidgetDataBuilderTest {

    private fun buildSampleWeek(): ScheduleWeekModel {
        val mon = LocalDate.of(2026, 12, 7)
        val tue = LocalDate.of(2026, 12, 8)
        return ScheduleWeekModel(
            id = 1L,
            academicYear = "2026–2027",
            weekNumber = 13,
            startDate = mon,
            endDate = LocalDate.of(2026, 12, 12),
            groupName = "ВР-1-26",
            sourceImagePath = null,
            importedAt = 1L,
            lessons = listOf(
                LessonItem(
                    date = mon, pairNumber = 1,
                    startTime = LocalTime.of(8, 0), endTime = LocalTime.of(9, 20),
                    originalSubject = "П/О", displaySubject = "П/О"
                ),
                LessonItem(
                    date = mon, pairNumber = 2,
                    startTime = LocalTime.of(9, 30), endTime = LocalTime.of(10, 50),
                    originalSubject = "Курсы КГ", displaySubject = "Курсы КГ"
                ),
                LessonItem(
                    date = tue, pairNumber = 1,
                    startTime = LocalTime.of(8, 0), endTime = LocalTime.of(9, 20),
                    originalSubject = "ЗОЖ", displaySubject = "ЗОЖ"
                )
            )
        )
    }

    @Test
    fun `handles widget added before any schedule exists`() {
        val next = WidgetDataBuilder.buildNextLesson(
            weeks = emptyList(),
            groupName = "ВР-1-26",
            today = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(8, 30)
        )
        assertFalse(next.hasSchedule)
        assertEquals("Нет расписания", next.title)

        val day = WidgetDataBuilder.buildDaySchedule(
            weeks = emptyList(),
            groupName = "ВР-1-26",
            today = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(8, 30),
            showCompleted = true,
            autoAdvanceNextDay = true
        )
        assertFalse(day.hasSchedule)
        assertTrue(day.lessons.isEmpty())
    }

    @Test
    fun `builds ongoing next lesson widget state`() {
        val week = buildSampleWeek()
        val next = WidgetDataBuilder.buildNextLesson(
            weeks = listOf(week),
            groupName = "ВР-1-26",
            today = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(8, 50)
        )
        assertTrue(next.hasSchedule)
        assertTrue(next.isOngoing)
        assertEquals("П/О", next.title)
        assertTrue(next.statusLabel.contains("30 мин"))
    }

    @Test
    fun `day widget advances to next day after classes finish when enabled`() {
        val week = buildSampleWeek()
        val day = WidgetDataBuilder.buildDaySchedule(
            weeks = listOf(week),
            groupName = "ВР-1-26",
            today = LocalDate.of(2026, 12, 7),
            nowTime = LocalTime.of(18, 0),
            showCompleted = true,
            autoAdvanceNextDay = true
        )
        assertTrue(day.dateLabel.startsWith("Следующий день"))
        assertEquals(1, day.lessons.size)
        assertEquals("ЗОЖ", day.lessons[0].displaySubject)
    }

    @Test
    fun `week widget marks today column accurately`() {
        val week = buildSampleWeek()
        val weekData = WidgetDataBuilder.buildWeekSchedule(
            weeks = listOf(week),
            groupName = "ВР-1-26",
            today = LocalDate.of(2026, 12, 8),
            nowTime = LocalTime.of(9, 0)
        )
        assertTrue(weekData.hasSchedule)
        assertEquals(6, weekData.days.size)
        assertTrue(weekData.days[1].isToday)
        assertFalse(weekData.days[0].isToday)
    }
}
