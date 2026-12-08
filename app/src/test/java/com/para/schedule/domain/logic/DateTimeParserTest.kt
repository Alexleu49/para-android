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
        val validCases = listOf(
            "8.00 - 9.20" to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "08:00–09:20" to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "8:00-9:20" to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "08.00 — 09.20" to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "09:30–10:50" to (LocalTime.of(9, 30) to LocalTime.of(10, 50)),
            "13.00 - 14.20" to (LocalTime.of(13, 0) to LocalTime.of(14, 20)),
            "17.30 - 18.50" to (LocalTime.of(17, 30) to LocalTime.of(18, 50)),
            "  8 . 00   —  9 . 20  " to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "13.OO - 14.20" to (LocalTime.of(13, 0) to LocalTime.of(14, 20)),
            "O8:OO–O9:2O" to (LocalTime.of(8, 0) to LocalTime.of(9, 20)),
            "I7.3O - I8.5O" to (LocalTime.of(17, 30) to LocalTime.of(18, 50)),
            "О8.ОО - О9.2О" to (LocalTime.of(8, 0) to LocalTime.of(9, 20))
        )

        for ((raw, expected) in validCases) {
            val normalized = DateTimeParser.normalizeOcrDigitsInNumbers(raw)
            val parsed = DateTimeParser.parseTimeRange(raw)
            assertNotNull(
                "Failed to parse time range for raw='$raw' (normalized='$normalized')",
                parsed
            )
            assertEquals(
                "Start time mismatch for raw='$raw' (normalized='$normalized')",
                expected.first,
                parsed!!.start
            )
            assertEquals(
                "End time mismatch for raw='$raw' (normalized='$normalized')",
                expected.second,
                parsed.end
            )
        }

        val invalidCases = listOf(
            "",
            "Время",
            "25.00 - 26.00",
            "10.00 - 09.00",
            "08.75 - 09.20",
            "09.30 - 09.30",
            "П/О"
        )
        for (raw in invalidCases) {
            val parsed = DateTimeParser.parseTimeRange(raw)
            assertNull("Expected null for invalid time input '$raw', got $parsed", parsed)
        }
    }

    @Test
    fun `does not corrupt Russian words or abbreviations when normalizing OCR digits`() {
        assertEquals("П/О", DateTimeParser.normalizeOcrDigitsInNumbers("П/О"))
        assertEquals("ЗОЖ", DateTimeParser.normalizeOcrDigitsInNumbers("ЗОЖ"))
        assertEquals("Время", DateTimeParser.normalizeOcrDigitsInNumbers("Время"))
        assertEquals("11 декабря 2026", DateTimeParser.normalizeOcrDigitsInNumbers("11 декабря 2026"))
        assertEquals("13.00 - 14.20", DateTimeParser.normalizeOcrDigitsInNumbers("13.OO - 14.20"))
    }
}
