package com.para.schedule.domain.logic

import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.LessonStatus
import com.para.schedule.domain.model.ScheduleWeekModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ScheduleStatusAndDiffTest {

    private fun sampleWeek(): ScheduleWeekModel {
        val mon = LocalDate.of(2026, 12, 7)
        val tue = LocalDate.of(2026, 12, 8)
        val lessons = listOf(
            LessonItem(
                date = mon, pairNumber = 1,
                startTime = LocalTime.of(8, 0), endTime = LocalTime.of(9, 20),
                originalSubject = "П/О", displaySubject = "П/О"
            ),
            LessonItem(
                date = mon, pairNumber = 2,
                startTime = LocalTime.of(9, 30), endTime = LocalTime.of(10, 50),
                originalSubject = "П/О", displaySubject = "П/О"
            ),
            LessonItem(
                date = tue, pairNumber = 1,
                startTime = LocalTime.of(8, 0), endTime = LocalTime.of(9, 20),
                originalSubject = "ЗОЖ", displaySubject = "ЗОЖ"
            )
        )
        return ScheduleWeekModel(
            id = 1L,
            academicYear = "2026–2027",
            weekNumber = 13,
            startDate = LocalDate.of(2026, 12, 7),
            endDate = LocalDate.of(2026, 12, 12),
            groupName = "ВР-1-26",
            sourceImagePath = null,
            importedAt = 1L,
            lessons = lessons
        )
    }

    @Test
    fun `resolves current and next lesson accurately`() {
        val week = sampleWeek()
        val mon = LocalDate.of(2026, 12, 7)
        val summary = ScheduleStatusCalculator.computeDaySummary(
            week = week,
            selectedDate = mon,
            nowDate = mon,
            nowTime = LocalTime.of(8, 40)
        )
        assertNotNull(summary.currentLesson)
        assertEquals(1, summary.currentLesson!!.pairNumber)
        assertEquals(40L, summary.minutesRemaining)
        assertNotNull(summary.nextLesson)
        assertEquals(2, summary.nextLesson!!.pairNumber)
        assertEquals(50L, summary.minutesUntilNext)
        assertFalse(summary.allFinishedForToday)
    }

    @Test
    fun `detects finished day and advances widget date`() {
        val week = sampleWeek()
        val mon = LocalDate.of(2026, 12, 7)
        val summary = ScheduleStatusCalculator.computeDaySummary(
            week = week,
            selectedDate = mon,
            nowDate = mon,
            nowTime = LocalTime.of(15, 0)
        )
        assertTrue(summary.allFinishedForToday)

        val widgetDate = ScheduleStatusCalculator.resolveWidgetTargetDate(
            week = week,
            today = mon,
            nowTime = LocalTime.of(15, 0),
            autoAdvanceNextDay = true
        )
        assertEquals(LocalDate.of(2026, 12, 8), widgetDate)
    }

    @Test
    fun `selects active week by calendar date`() {
        val w12 = sampleWeek().copy(
            id = 1L, weekNumber = 12,
            startDate = LocalDate.of(2026, 11, 30),
            endDate = LocalDate.of(2026, 12, 5)
        )
        val w13 = sampleWeek().copy(id = 2L, weekNumber = 13)
        val active = ScheduleStatusCalculator.resolveActiveWeek(
            listOf(w12, w13),
            LocalDate.of(2026, 12, 9)
        )
        assertEquals(13, active?.weekNumber)
    }

    @Test
    fun `detects exact duplicate and individual changes in diff`() {
        val week = sampleWeek()
        val exact = ScheduleDiffCalculator.compare(1L, week.lessons, week.lessons)
        assertTrue(exact.isExactDuplicate)

        val modified = week.lessons.toMutableList()
        modified[0] = modified[0].copy(originalSubject = "Химия", displaySubject = "Химия")
        modified.add(
            LessonItem(
                date = LocalDate.of(2026, 12, 8), pairNumber = 2,
                startTime = LocalTime.of(9, 30), endTime = LocalTime.of(10, 50),
                originalSubject = "Физ-ра", displaySubject = "Физ-ра"
            )
        )
        val diff = ScheduleDiffCalculator.compare(1L, week.lessons, modified)
        assertFalse(diff.isExactDuplicate)
        assertEquals(1, diff.subjectChanged.size)
        assertEquals(1, diff.added.size)
        assertEquals(0, diff.removed.size)
    }

    @Test
    fun `computes lesson status enum transitions`() {
        val mon = LocalDate.of(2026, 12, 7)
        val (s1, _) = ScheduleStatusCalculator.computeLessonStatus(
            mon, LocalTime.of(8, 0), LocalTime.of(9, 20), mon, LocalTime.of(7, 50)
        )
        assertEquals(LessonStatus.UPCOMING, s1)

        val (s2, p2) = ScheduleStatusCalculator.computeLessonStatus(
            mon, LocalTime.of(8, 0), LocalTime.of(9, 20), mon, LocalTime.of(8, 40)
        )
        assertEquals(LessonStatus.ONGOING, s2)
        assertEquals(0.5f, p2, 0.01f)

        val (s3, _) = ScheduleStatusCalculator.computeLessonStatus(
            mon, LocalTime.of(8, 0), LocalTime.of(9, 20), mon, LocalTime.of(9, 20)
        )
        assertEquals(LessonStatus.COMPLETED, s3)
    }
}
