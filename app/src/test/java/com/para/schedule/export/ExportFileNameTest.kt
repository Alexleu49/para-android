package com.para.schedule.export

import com.para.schedule.domain.model.ScheduleWeekModel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ExportFileNameTest {

    @Test
    fun `builds clean transliterated PNG filename`() {
        val week = ScheduleWeekModel(
            id = 1L,
            academicYear = "2026–2027",
            weekNumber = 13,
            startDate = LocalDate.of(2026, 12, 7),
            endDate = LocalDate.of(2026, 12, 12),
            groupName = "ВР-1-26",
            sourceImagePath = null,
            importedAt = 1L,
            lessons = emptyList()
        )
        assertEquals("Para_VR-1-26_Week13_2026.png", ScheduleImageExporter.buildExportFileName(week))
    }
}
