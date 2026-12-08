package com.para.schedule.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DateTimeParserTest {

    @Test
    fun `parses header metadata accurately`() {
        val meta = DateTimeParser.parseHeaderMetadata(
            "Расписание занятий 2026-2027 учебный год   13-я неделя"
        )
        assertEquals("2026–2027", meta.academicYear)
        assertEquals(13, meta.weekNumber)
    }

    @Test
    fun `parses numeric and OCR-noisy dates`() {
        assertEquals(LocalDate.of(2026, 12, 7), DateTimeParser.parseDate("07.12.26"))
        assertEquals(LocalDate.of(2026, 12, 8), DateTimeParser.parseDate("08.12.2026"))
        assertEquals(LocalDate.of(2026, 12, 9), DateTimeParser.parseDate("O9.12.26"))
        assertEquals(LocalDate.of(2026, 12, 10), DateTimeParser.parseDate("101226"))
        assertEquals(LocalDate.of(2026, 12, 11), DateTimeParser.parseDate("11 декабря 2026"))
        assertNull(DateTimeParser.parseDate("Время"))
    }

    @Test
    fun `parses time intervals with dots colons dashes and OCR glitches`() {
        val t1 = DateTimeParser.parseTimeRange("8.00 - 9.20")
        assertNotNull(t1)
        assertEquals(LocalTime.of(8, 0), t1!!.start)
        assertEquals(LocalTime.of(9, 20), t1.end)

        val t2 = DateTimeParser.parseTimeRange("09:30–10:50")
        assertNotNull(t2)
        assertEquals(LocalTime.of(9, 30), t2!!.start)
        assertEquals(LocalTime.of(10, 50), t2.end)

        val t3 = DateTimeParser.parseTimeRange("13.OO - 14.20")
        assertNotNull(t3)
        assertEquals(LocalTime.of(13, 0), t3!!.start)
        assertEquals(LocalTime.of(14, 20), t3.end)
    }
}
