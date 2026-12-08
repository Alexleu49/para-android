package com.para.schedule.domain.model

import java.time.LocalDate
import java.time.LocalTime

enum class LessonStatus {
    UPCOMING,
    ONGOING,
    COMPLETED
}

data class LessonItem(
    val id: Long = 0L,
    val date: LocalDate,
    val pairNumber: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val originalSubject: String,
    val displaySubject: String,
    val room: String? = null,
    val extraInfo: String? = null,
    val cellColorHex: String? = null,
    val confidence: Float? = null,
    val sourceCropRect: String? = null,
    val status: LessonStatus = LessonStatus.UPCOMING,
    val progressFraction: Float = 0f
)

data class ScheduleWeekModel(
    val id: Long = 0L,
    val academicYear: String,
    val weekNumber: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val groupName: String,
    val sourceImagePath: String?,
    val importedAt: Long,
    val lessons: List<LessonItem>,
    val detectedDateColRect: String? = null,
    val detectedTimeColRect: String? = null,
    val detectedGroupColRect: String? = null,
    val detectedHeaderRect: String? = null
)

data class DayBannerSummary(
    val currentLesson: LessonItem?,
    val minutesRemaining: Long?,
    val nextLesson: LessonItem?,
    val minutesUntilNext: Long?,
    val allFinishedForToday: Boolean,
    val hasScheduleForWeek: Boolean,
    val hasLessonsOnSelectedDay: Boolean
)

data class LessonChange(
    val oldLesson: LessonItem,
    val newLesson: LessonItem
)

data class ScheduleDiff(
    val existingWeekId: Long,
    val added: List<LessonItem>,
    val removed: List<LessonItem>,
    val subjectChanged: List<LessonChange>,
    val timeChanged: List<LessonChange>
) {
    val isExactDuplicate: Boolean
        get() = added.isEmpty() && removed.isEmpty() && subjectChanged.isEmpty() && timeChanged.isEmpty()

    val totalChangesCount: Int
        get() = added.size + removed.size + subjectChanged.size + timeChanged.size
}

enum class OcrStage(val titleRu: String, val baseProgress: Float) {
    PREPARING_IMAGE("Подготовка изображения", 0.10f),
    DETECTING_TABLE("Поиск структуры таблицы", 0.25f),
    DETECTING_GROUP("Поиск столбца группы", 0.40f),
    RECOGNIZING_LESSONS("Распознавание занятий", 0.45f),
    BUILDING_SCHEDULE("Формирование расписания", 0.95f)
}

data class OcrProgress(
    val stage: OcrStage,
    val fraction: Float,
    val detail: String = ""
)

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun encode(): String = "$left,$top,$right,$bottom"

    companion object {
        fun decode(encoded: String?): NormalizedRect? {
            if (encoded.isNullOrBlank()) return null
            val parts = encoded.split(",")
            if (parts.size != 4) return null
            val l = parts[0].toFloatOrNull() ?: return null
            val t = parts[1].toFloatOrNull() ?: return null
            val r = parts[2].toFloatOrNull() ?: return null
            val b = parts[3].toFloatOrNull() ?: return null
            return NormalizedRect(l, t, r, b)
        }
    }
}

data class DetectedGroupColumn(
    val columnIndex: Int,
    val rawHeaderText: String,
    val normalizedName: String,
    val matchScore: Float,
    val leftPx: Int,
    val rightPx: Int,
    val topPx: Int,
    val bottomPx: Int
)

data class DraftLesson(
    val tempId: String,
    val date: LocalDate,
    val pairNumber: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val originalSubject: String,
    val rawOcrText: String,
    val room: String? = null,
    val extraInfo: String? = null,
    val cellColorHex: String? = null,
    val confidence: Float = 1.0f,
    val isUncertain: Boolean = false,
    val sourceCropRect: NormalizedRect? = null
)

data class ParsedScheduleDraft(
    val academicYear: String,
    val weekNumber: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val groupName: String,
    val detectedColumns: List<DetectedGroupColumn>,
    val selectedColumnIndex: Int,
    val lessons: List<DraftLesson>,
    val warnings: List<String>,
    val localSourceImagePath: String?,
    val dateColRect: NormalizedRect? = null,
    val timeColRect: NormalizedRect? = null,
    val groupColRect: NormalizedRect? = null,
    val headerRect: NormalizedRect? = null
)

enum class OcrErrorType {
    LOW_QUALITY_IMAGE,
    TABLE_NOT_FOUND,
    GROUP_NOT_FOUND,
    DATES_NOT_RECOGNIZED,
    PARTIAL_RECOGNITION,
    IMAGE_CROPPED_OR_ROTATED,
    INSUFFICIENT_STORAGE,
    CANCELLED,
    UNEXPECTED
}

sealed interface OcrOutcome {
    data class Success(val draft: ParsedScheduleDraft) : OcrOutcome
    data class NeedsGroupSelection(
        val columns: List<DetectedGroupColumn>,
        val targetGroup: String,
        val imageWidth: Int,
        val imageHeight: Int,
        val localSourceImagePath: String?
    ) : OcrOutcome

    data class Failure(
        val type: OcrErrorType,
        val message: String,
        val suggestedAction: String,
        val localSourceImagePath: String? = null
    ) : OcrOutcome
}
