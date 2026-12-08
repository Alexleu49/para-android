package com.para.schedule.ocr

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.para.schedule.domain.logic.GroupNormalizer
import com.para.schedule.domain.model.DraftLesson
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.OcrOutcome
import com.para.schedule.domain.model.ScheduleWeekModel
import com.para.schedule.export.ExportOptions
import com.para.schedule.export.ExportSourceMode
import com.para.schedule.export.ScheduleImageExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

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

        if (outcome !is OcrOutcome.Success) {
            val failureReport = "=== OCR DIAGNOSTIC REPORT ===\nOutcome was NOT Success: $outcome\n"
            persistDiagnosticReport(appContext, failureReport)
            fail(failureReport)
        }

        val draft = (outcome as OcrOutcome.Success).draft
        val mismatches = mutableListOf<String>()
        val report = StringBuilder()
        report.appendLine("=== PARA OCR 22-LESSON DIAGNOSTIC REPORT ===")

        // 1. Verify group, week, year, date span (collect mismatches without aborting)
        val normalizedGroup = GroupNormalizer.normalize(draft.groupName)
        if (normalizedGroup != "ВР-1-26") {
            mismatches.add("Group mismatch: expected 'ВР-1-26' got '$normalizedGroup'")
        }
        if (draft.weekNumber != 13) {
            mismatches.add("Week number mismatch: expected 13 got ${draft.weekNumber}")
        }
        if (draft.academicYear != "2026–2027") {
            mismatches.add("Academic year mismatch: expected '2026–2027' got '${draft.academicYear}'")
        }
        if (draft.startDate != LocalDate.of(2026, 12, 7)) {
            mismatches.add("Start date mismatch: expected 2026-12-07 got ${draft.startDate}")
        }
        if (draft.endDate != LocalDate.of(2026, 12, 12)) {
            mismatches.add("End date mismatch: expected 2026-12-12 got ${draft.endDate}")
        }
        if (draft.lessons.size != expectedVr126Week13.size) {
            mismatches.add("Lesson count mismatch: expected ${expectedVr126Week13.size} got ${draft.lessons.size}")
        }

        report.appendLine(
            "Header: group=$normalizedGroup, week=${draft.weekNumber}, year=${draft.academicYear}, " +
                "span=${draft.startDate}..${draft.endDate}, lessons=${draft.lessons.size}/${expectedVr126Week13.size}"
        )
        if (draft.warnings.isNotEmpty()) {
            report.appendLine("Warnings: ${draft.warnings.joinToString(" | ")}")
        }
        report.appendLine("--- ALL 22 LESSONS ---")

        // 2. Match & compare ALL 22 lessons without short-circuiting on first mismatch
        val actualSorted = draft.lessons.sortedWith(compareBy({ it.date }, { it.startTime }))
        val usedIndices = mutableSetOf<Int>()

        expectedVr126Week13.forEachIndexed { idx, expected ->
            val matchedIndex = findBestMatchingLessonIndex(expected, actualSorted, usedIndices)
            if (matchedIndex == null) {
                val msg = "Lesson #$idx (${expected.date} ${expected.start}-${expected.end}) MISSING"
                mismatches.add(msg)
                report.appendLine(
                    "#$idx | ${expected.date} ${expected.start}-${expected.end} | " +
                        "exp='${expected.subjectNormalized}' | raw='<MISSING>' | norm='<MISSING>' | " +
                        "conf=0% | STATUS=MISSING"
                )
            } else {
                usedIndices.add(matchedIndex)
                val actual = actualSorted[matchedIndex]
                val lessonIssues = mutableListOf<String>()

                if (actual.date != expected.date) {
                    lessonIssues.add("date exp=${expected.date} got=${actual.date}")
                }
                if (actual.startTime != expected.start) {
                    lessonIssues.add("start exp=${expected.start} got=${actual.startTime}")
                }
                if (actual.endTime != expected.end) {
                    lessonIssues.add("end exp=${expected.end} got=${actual.endTime}")
                }

                val normActual = actual.originalSubject.lowercase().replace(" ", "")
                val normExpected = expected.subjectNormalized.lowercase().replace(" ", "")
                val subjectOk = normActual.isNotBlank() &&
                    (normActual.contains(normExpected) || normExpected.contains(normActual))
                if (!subjectOk) {
                    lessonIssues.add("subject exp='${expected.subjectNormalized}' got='${actual.originalSubject}'")
                }

                val status = if (lessonIssues.isEmpty()) {
                    "OK"
                } else {
                    val joined = lessonIssues.joinToString("; ")
                    mismatches.add("Lesson #$idx mismatch: $joined (raw='${actual.rawOcrText}')")
                    "MISMATCH($joined)"
                }

                val confPct = (actual.confidence * 100f).roundToInt()
                val rawCompact = actual.rawOcrText.replace('\n', ' ').trim()
                report.appendLine(
                    "#$idx | ${actual.date} ${actual.startTime}-${actual.endTime} | " +
                        "exp='${expected.subjectNormalized}' | raw='$rawCompact' | norm='${actual.originalSubject}' | " +
                        "conf=$confPct% | color=${actual.cellColorHex ?: "none"} | STATUS=$status"
                )
            }
        }

        // Report any unexpected extra lessons not paired to the 22 expected slots
        actualSorted.forEachIndexed { idx, extra ->
            if (idx !in usedIndices) {
                val rawCompact = extra.rawOcrText.replace('\n', ' ').trim()
                val confPct = (extra.confidence * 100f).roundToInt()
                val msg = "Extra lesson detected: ${extra.date} ${extra.startTime}-${extra.endTime} '${extra.originalSubject}' (raw='$rawCompact')"
                mismatches.add(msg)
                report.appendLine(
                    "EXTRA | ${extra.date} ${extra.startTime}-${extra.endTime} | " +
                        "raw='$rawCompact' | norm='${extra.originalSubject}' | conf=$confPct% | STATUS=EXTRA"
                )
            }
        }

        // 3. Verify highlight detection (Tuesday pair 1 ЗОЖ is yellow)
        val zojLesson = actualSorted.firstOrNull {
            it.date == LocalDate.of(2026, 12, 8) && it.startTime == LocalTime.of(8, 0)
        }
        val highlightOk = zojLesson?.cellColorHex != null
        if (!highlightOk) {
            mismatches.add("Yellow highlight on Tuesday pair 1 (ЗОЖ) was not extracted")
        }
        report.appendLine("Highlight check (2026-12-08 08:00 ЗОЖ): color=${zojLesson?.cellColorHex ?: "null"} -> ${if (highlightOk) "OK" else "FAIL"}")

        // 4. Verify Mode B original table crop export stitches Date + Time + Group columns
        val modeBCheck = runCatching {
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
            val dims = "${modeBBmp.width}x${modeBBmp.height}"
            val ok = modeBBmp.width >= 400 && modeBBmp.height >= 400
            modeBBmp.recycle()
            ok to dims
        }

        modeBCheck.onSuccess { (ok, dims) ->
            if (!ok) {
                mismatches.add("Mode B bitmap dimensions too small: $dims")
            }
            report.appendLine("Mode B export: $dims -> ${if (ok) "OK" else "FAIL"}")
        }.onFailure { err ->
            mismatches.add("Mode B export threw exception: ${err.message}")
            report.appendLine("Mode B export: EXCEPTION(${err.message})")
        }

        report.appendLine("Summary: ${mismatches.size} mismatch(es)")
        if (mismatches.isNotEmpty()) {
            report.appendLine("--- MISMATCHES ---")
            mismatches.forEach { report.appendLine(" - $it") }
        }

        val fullReport = report.toString()
        persistDiagnosticReport(appContext, fullReport)

        if (mismatches.isNotEmpty()) {
            fail(fullReport)
        }
    }

    private fun findBestMatchingLessonIndex(
        expected: ExpectedLesson,
        actualSorted: List<DraftLesson>,
        usedIndices: Set<Int>
    ): Int? {
        val exactMatch = actualSorted.indices.firstOrNull { i ->
            i !in usedIndices &&
                actualSorted[i].date == expected.date &&
                actualSorted[i].startTime == expected.start
        }
        if (exactMatch != null) return exactMatch

        val sameDayNearest = actualSorted.indices
            .filter { i -> i !in usedIndices && actualSorted[i].date == expected.date }
            .minByOrNull { i ->
                abs(actualSorted[i].startTime.toSecondOfDay() - expected.start.toSecondOfDay())
            }
        return sameDayNearest
    }

    private fun persistDiagnosticReport(context: Context, report: String) {
        report.lineSequence().forEach { line ->
            Log.i("ParaOcrDiagnostic", line)
        }
        println(report)
        runCatching {
            val externalDir = context.getExternalFilesDir(null)
            if (externalDir != null) {
                externalDir.mkdirs()
                File(externalDir, "ocr_diagnostic_report.txt").writeText(report, Charsets.UTF_8)
            }
        }
        runCatching {
            File(context.filesDir, "ocr_diagnostic_report.txt").writeText(report, Charsets.UTF_8)
        }
    }
}
