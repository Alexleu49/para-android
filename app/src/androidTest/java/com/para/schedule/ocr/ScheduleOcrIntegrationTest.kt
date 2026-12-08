package com.para.schedule.ocr

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.para.schedule.domain.logic.GroupNormalizer
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.OcrOutcome
import com.para.schedule.domain.model.ScheduleWeekModel
import com.para.schedule.export.ExportOptions
import com.para.schedule.export.ExportSourceMode
import com.para.schedule.export.ScheduleImageExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class ScheduleOcrIntegrationTest {

    private data class ExpectedLesson(
        val date: LocalDate,
        val start: LocalTime,
        val end: LocalTime,
        val subjectNormalized: String
    )

    private val expectedVr126Week13 = listOf(
        // Monday, 7 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 7), LocalTime.of(8, 0), LocalTime.of(9, 20), "п/о"),
        ExpectedLesson(LocalDate.of(2026, 12, 7), LocalTime.of(9, 30), LocalTime.of(10, 50), "п/о"),
        ExpectedLesson(LocalDate.of(2026, 12, 7), LocalTime.of(11, 0), LocalTime.of(12, 20), "п/о"),
        ExpectedLesson(LocalDate.of(2026, 12, 7), LocalTime.of(13, 0), LocalTime.of(14, 20), "курсы кг"),
        // Tuesday, 8 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 8), LocalTime.of(8, 0), LocalTime.of(9, 20), "зож"),
        ExpectedLesson(LocalDate.of(2026, 12, 8), LocalTime.of(9, 30), LocalTime.of(10, 50), "физ-ра"),
        ExpectedLesson(LocalDate.of(2026, 12, 8), LocalTime.of(11, 0), LocalTime.of(12, 20), "физ-ра"),
        ExpectedLesson(LocalDate.of(2026, 12, 8), LocalTime.of(13, 0), LocalTime.of(14, 20), "физика"),
        // Wednesday, 9 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 9), LocalTime.of(8, 0), LocalTime.of(9, 20), "химия"),
        ExpectedLesson(LocalDate.of(2026, 12, 9), LocalTime.of(9, 30), LocalTime.of(10, 50), "техн.соб.java"),
        ExpectedLesson(LocalDate.of(2026, 12, 9), LocalTime.of(11, 0), LocalTime.of(12, 20), "техн.соб.java"),
        ExpectedLesson(LocalDate.of(2026, 12, 9), LocalTime.of(13, 0), LocalTime.of(14, 20), "курсы кг"),
        // Thursday, 10 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 10), LocalTime.of(8, 0), LocalTime.of(9, 20), "физика"),
        ExpectedLesson(LocalDate.of(2026, 12, 10), LocalTime.of(9, 30), LocalTime.of(10, 50), "русс.литер."),
        ExpectedLesson(LocalDate.of(2026, 12, 10), LocalTime.of(11, 0), LocalTime.of(12, 20), "русс.литер."),
        // Friday, 11 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 11), LocalTime.of(8, 0), LocalTime.of(9, 20), "техн.соб.java"),
        ExpectedLesson(LocalDate.of(2026, 12, 11), LocalTime.of(9, 30), LocalTime.of(10, 50), "техн.соб.java"),
        ExpectedLesson(LocalDate.of(2026, 12, 11), LocalTime.of(11, 0), LocalTime.of(12, 20), "физика"),
        ExpectedLesson(LocalDate.of(2026, 12, 11), LocalTime.of(13, 0), LocalTime.of(14, 20), "физика"),
        // Saturday, 12 December 2026
        ExpectedLesson(LocalDate.of(2026, 12, 12), LocalTime.of(8, 0), LocalTime.of(9, 20), "п/о"),
        ExpectedLesson(LocalDate.of(2026, 12, 12), LocalTime.of(9, 30), LocalTime.of(10, 50), "п/о"),
        ExpectedLesson(LocalDate.of(2026, 12, 12), LocalTime.of(11, 0), LocalTime.of(12, 20), "п/о")
    )

    @Test
    fun fullTesseractOcrMatchesReferenceScheduleAndExportsOriginalTable() = runBlocking {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val testContext = InstrumentationRegistry.getInstrumentation().context

        val sampleFile = File(appContext.cacheDir, "test_sample_schedule.jpeg")
        testContext.assets.open("sample_schedule.jpeg").use { input ->
            FileOutputStream(sampleFile).use { output -> input.copyTo(output) }
        }

        val tessManager = TessDataManager(appContext)
        val pipeline = ScheduleOcrPipeline(appContext, tessManager)

        val outcome = pipeline.processImage(
            imageUri = Uri.fromFile(sampleFile),
            targetGroup = "ВР-1-26",
            onProgress = {}
        )

        assertTrue("Expected OcrOutcome.Success, got $outcome", outcome is OcrOutcome.Success)
        val draft = (outcome as OcrOutcome.Success).draft

        // 1. Verify group, week, year, date span
        assertEquals("ВР-1-26", GroupNormalizer.normalize(draft.groupName))
        assertEquals(13, draft.weekNumber)
        assertEquals("2026–2027", draft.academicYear)
        assertEquals(LocalDate.of(2026, 12, 7), draft.startDate)
        assertEquals(LocalDate.of(2026, 12, 12), draft.endDate)

        // 2. Verify all 22 lessons (date, startTime, endTime, subject)
        assertEquals("Must extract exactly 22 lessons", 22, draft.lessons.size)

        val actualSorted = draft.lessons.sortedWith(compareBy({ it.date }, { it.startTime }))
        expectedVr126Week13.forEachIndexed { idx, expected ->
            val actual = actualSorted[idx]
            assertEquals("Lesson #$idx date mismatch", expected.date, actual.date)
            assertEquals("Lesson #$idx start time mismatch", expected.start, actual.startTime)
            assertEquals("Lesson #$idx end time mismatch", expected.end, actual.endTime)
            val normActual = actual.originalSubject.lowercase().replace(" ", "")
            val normExpected = expected.subjectNormalized.lowercase().replace(" ", "")
            assertTrue(
                "Lesson #$idx subject mismatch: expected '${expected.subjectNormalized}' got '${actual.originalSubject}'",
                normActual.contains(normExpected) || normExpected.contains(normActual)
            )
        }

        // 3. Verify highlight detection (Tuesday pair 1 ЗОЖ is yellow)
        val tueLesson1 = actualSorted[4]
        assertNotNull("Yellow highlight on ЗОЖ must be extracted", tueLesson1.cellColorHex)

        // 4. Verify Mode B original table crop export stitches Date + Time + Group columns
        val weekModel = ScheduleWeekModel(
            id = 1L,
            academicYear = draft.academicYear,
            weekNumber = draft.weekNumber,
            startDate = draft.startDate,
            endDate = draft.endDate,
            groupName = draft.groupName,
            sourceImagePath = draft.localSourceImagePath,
            importedAt = System.currentTimeMillis(),
            lessons = actualSorted.map {
                LessonItem(
                    date = it.date,
                    pairNumber = it.pairNumber,
                    startTime = it.startTime,
                    endTime = it.endTime,
                    originalSubject = it.originalSubject,
                    displaySubject = it.originalSubject,
                    cellColorHex = it.cellColorHex
                )
            },
            detectedDateColRect = draft.dateColRect?.encode(),
            detectedTimeColRect = draft.timeColRect?.encode(),
            detectedGroupColRect = draft.groupColRect?.encode(),
            detectedHeaderRect = draft.headerRect?.encode()
        )

        val modeBBmp = ScheduleImageExporter.generateBitmap(
            weekModel,
            ExportOptions(sourceMode = ExportSourceMode.ORIGINAL_TABLE_CROP)
        )
        assertTrue(modeBBmp.width >= 400 && modeBBmp.height >= 400)
        modeBBmp.recycle()
    }
}
