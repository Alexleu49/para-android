package com.para.schedule.data.repository

import android.content.Context
import com.para.schedule.data.local.ParaDatabase
import com.para.schedule.data.local.dao.ScheduleWeekWithLessons
import com.para.schedule.data.local.entity.AbbreviationEntity
import com.para.schedule.data.local.entity.LessonEntity
import com.para.schedule.data.local.entity.ScheduleWeekEntity
import com.para.schedule.data.local.entity.SubjectColorEntity
import com.para.schedule.data.local.entity.WidgetConfigEntity
import com.para.schedule.domain.logic.GroupNormalizer
import com.para.schedule.domain.logic.ScheduleDiffCalculator
import com.para.schedule.domain.logic.SubjectCleaner
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.ParsedScheduleDraft
import com.para.schedule.domain.model.ScheduleDiff
import com.para.schedule.domain.model.ScheduleWeekModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File

class ScheduleRepository(
    private val context: Context,
    private val db: ParaDatabase
) {
    private val scheduleDao = db.scheduleDao()
    private val abbreviationDao = db.abbreviationDao()
    private val subjectColorDao = db.subjectColorDao()
    private val widgetConfigDao = db.widgetConfigDao()

    fun observeWeeksForGroup(groupName: String): Flow<List<ScheduleWeekModel>> {
        val normGroup = GroupNormalizer.normalize(groupName)
        return combine(
            scheduleDao.observeWeeksForGroup(normGroup),
            abbreviationDao.observeAll(),
            subjectColorDao.observeAll()
        ) { weeks, abbrs, colors ->
            val abbrMap = abbrs.filter { it.isUserConfirmed }
                .associate { it.shortForm.trim().lowercase() to it.fullForm }
            val colorMap = colors.associate { it.subjectNormalized to it.colorHex }
            weeks.map { it.toDomain(abbrMap, colorMap) }
        }
    }

    fun observeAllWeeks(): Flow<List<ScheduleWeekModel>> {
        return combine(
            scheduleDao.observeAllWeeks(),
            abbreviationDao.observeAll(),
            subjectColorDao.observeAll()
        ) { weeks, abbrs, colors ->
            val abbrMap = abbrs.filter { it.isUserConfirmed }
                .associate { it.shortForm.trim().lowercase() to it.fullForm }
            val colorMap = colors.associate { it.subjectNormalized to it.colorHex }
            weeks.map { it.toDomain(abbrMap, colorMap) }
        }
    }

    fun observeWeekById(weekId: Long): Flow<ScheduleWeekModel?> {
        return combine(
            scheduleDao.observeWeekById(weekId),
            abbreviationDao.observeAll(),
            subjectColorDao.observeAll()
        ) { week, abbrs, colors ->
            val abbrMap = abbrs.filter { it.isUserConfirmed }
                .associate { it.shortForm.trim().lowercase() to it.fullForm }
            val colorMap = colors.associate { it.subjectNormalized to it.colorHex }
            week?.toDomain(abbrMap, colorMap)
        }
    }

    suspend fun getWeeksForGroupOnce(groupName: String): List<ScheduleWeekModel> = withContext(Dispatchers.IO) {
        val normGroup = GroupNormalizer.normalize(groupName)
        val abbrMap = abbreviationDao.getAllOnce().filter { it.isUserConfirmed }
            .associate { it.shortForm.trim().lowercase() to it.fullForm }
        val colorMap = subjectColorDao.getAllOnce().associate { it.subjectNormalized to it.colorHex }
        scheduleDao.getWeeksForGroupOnce(normGroup).map { it.toDomain(abbrMap, colorMap) }
    }

    suspend fun getWeekByIdOnce(weekId: Long): ScheduleWeekModel? = withContext(Dispatchers.IO) {
        val abbrMap = abbreviationDao.getAllOnce().filter { it.isUserConfirmed }
            .associate { it.shortForm.trim().lowercase() to it.fullForm }
        val colorMap = subjectColorDao.getAllOnce().associate { it.subjectNormalized to it.colorHex }
        scheduleDao.getWeekByIdOnce(weekId)?.toDomain(abbrMap, colorMap)
    }

    suspend fun checkExistingWeekDiff(draft: ParsedScheduleDraft): ScheduleDiff? = withContext(Dispatchers.IO) {
        val normGroup = GroupNormalizer.normalize(draft.groupName)
        val existing = scheduleDao.findMatchingWeek(
            groupName = normGroup,
            weekNumber = draft.weekNumber,
            academicYear = draft.academicYear
        ) ?: return@withContext null

        val existingDomain = existing.toDomain(emptyMap(), emptyMap())
        val incomingLessons = draft.lessons.map { d ->
            LessonItem(
                date = d.date,
                pairNumber = d.pairNumber,
                startTime = d.startTime,
                endTime = d.endTime,
                originalSubject = d.originalSubject,
                displaySubject = d.originalSubject,
                room = d.room,
                extraInfo = d.extraInfo,
                cellColorHex = d.cellColorHex,
                confidence = d.confidence,
                sourceCropRect = d.sourceCropRect?.encode()
            )
        }
        ScheduleDiffCalculator.compare(
            existingWeekId = existing.week.id,
            existingLessons = existingDomain.lessons,
            incomingLessons = incomingLessons
        )
    }

    suspend fun saveDraft(
        draft: ParsedScheduleDraft,
        replaceExistingWeekId: Long? = null
    ): Long = withContext(Dispatchers.IO) {
        val normGroup = GroupNormalizer.normalize(draft.groupName)
        val abbrMap = abbreviationDao.getAllOnce().filter { it.isUserConfirmed }
            .associate { it.shortForm.trim().lowercase() to it.fullForm }

        val weekEntity = ScheduleWeekEntity(
            academicYear = draft.academicYear,
            weekNumber = draft.weekNumber,
            startDate = draft.startDate,
            endDate = draft.endDate,
            groupName = normGroup,
            sourceImagePath = draft.localSourceImagePath,
            importedAt = System.currentTimeMillis(),
            detectedDateColRect = draft.dateColRect?.encode(),
            detectedTimeColRect = draft.timeColRect?.encode(),
            detectedGroupColRect = draft.groupColRect?.encode(),
            detectedHeaderRect = draft.headerRect?.encode()
        )

        val lessonEntities = draft.lessons.map { d ->
            val display = SubjectCleaner.applyConfirmedAbbreviation(d.originalSubject, abbrMap)
            LessonEntity(
                scheduleWeekId = 0L,
                date = d.date,
                pairNumber = d.pairNumber,
                startTime = d.startTime,
                endTime = d.endTime,
                originalSubject = d.originalSubject,
                displaySubject = display,
                room = d.room,
                extraInfo = d.extraInfo,
                cellColorHex = d.cellColorHex,
                confidence = d.confidence,
                sourceCropRect = d.sourceCropRect?.encode()
            )
        }

        scheduleDao.saveWeekWithLessons(
            week = weekEntity,
            lessons = lessonEntities,
            replaceExistingWeekId = replaceExistingWeekId
        )
    }

    suspend fun updateExistingWeek(week: ScheduleWeekModel): Long = withContext(Dispatchers.IO) {
        val abbrMap = abbreviationDao.getAllOnce().filter { it.isUserConfirmed }
            .associate { it.shortForm.trim().lowercase() to it.fullForm }

        val entity = ScheduleWeekEntity(
            id = week.id,
            academicYear = week.academicYear,
            weekNumber = week.weekNumber,
            startDate = week.startDate,
            endDate = week.endDate,
            groupName = GroupNormalizer.normalize(week.groupName),
            sourceImagePath = week.sourceImagePath,
            importedAt = week.importedAt,
            detectedDateColRect = week.detectedDateColRect,
            detectedTimeColRect = week.detectedTimeColRect,
            detectedGroupColRect = week.detectedGroupColRect,
            detectedHeaderRect = week.detectedHeaderRect
        )
        val lessonEntities = week.lessons.map { l ->
            LessonEntity(
                scheduleWeekId = week.id,
                date = l.date,
                pairNumber = l.pairNumber,
                startTime = l.startTime,
                endTime = l.endTime,
                originalSubject = l.originalSubject,
                displaySubject = SubjectCleaner.applyConfirmedAbbreviation(l.originalSubject, abbrMap),
                room = l.room,
                extraInfo = l.extraInfo,
                cellColorHex = l.cellColorHex,
                confidence = l.confidence,
                sourceCropRect = l.sourceCropRect
            )
        }
        scheduleDao.saveWeekWithLessons(entity, lessonEntities, replaceExistingWeekId = week.id)
    }

    suspend fun deleteWeek(weekId: Long) = withContext(Dispatchers.IO) {
        val existing = scheduleDao.getWeekByIdOnce(weekId)
        existing?.week?.sourceImagePath?.let { path ->
            runCatching { File(path).delete() }
        }
        scheduleDao.deleteWeekById(weekId)
    }

    suspend fun deleteSourceImageForWeek(weekId: Long) = withContext(Dispatchers.IO) {
        val existing = scheduleDao.getWeekByIdOnce(weekId)
        existing?.week?.sourceImagePath?.let { path ->
            runCatching { File(path).delete() }
        }
        scheduleDao.clearSourceImagePath(weekId)
    }

    suspend fun deleteAllSourceImages() = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "schedule_sources")
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        scheduleDao.clearAllSourceImagePaths()
    }

    suspend fun clearAllData() = withContext(Dispatchers.IO) {
        deleteAllSourceImages()
        scheduleDao.deleteAllWeeks()
        subjectColorDao.deleteAll()
        abbreviationDao.deleteAll()
        abbreviationDao.insertAllIgnore(ParaDatabase.DEFAULT_SUGGESTED_ABBREVIATIONS)
    }

    fun observeAbbreviations(): Flow<List<AbbreviationEntity>> = abbreviationDao.observeAll()

    suspend fun saveAbbreviation(shortForm: String, fullForm: String, confirmed: Boolean, id: Long = 0L) {
        abbreviationDao.upsert(
            AbbreviationEntity(
                id = id,
                shortForm = shortForm.trim(),
                fullForm = fullForm.trim(),
                isUserConfirmed = confirmed
            )
        )
    }

    suspend fun deleteAbbreviation(id: Long) = abbreviationDao.deleteById(id)

    fun observeSubjectColors(): Flow<List<SubjectColorEntity>> = subjectColorDao.observeAll()

    suspend fun setSubjectColor(subject: String, colorHex: String) {
        subjectColorDao.upsert(
            SubjectColorEntity(
                subjectNormalized = SubjectCleaner.normalizeKey(subject),
                colorHex = colorHex
            )
        )
    }

    suspend fun deleteSubjectColor(subject: String) {
        subjectColorDao.delete(SubjectCleaner.normalizeKey(subject))
    }

    suspend fun getWidgetConfig(appWidgetId: Int, defaultType: String): WidgetConfigEntity =
        widgetConfigDao.getById(appWidgetId) ?: WidgetConfigEntity(
            appWidgetId = appWidgetId,
            widgetType = defaultType
        )

    suspend fun saveWidgetConfig(config: WidgetConfigEntity) = widgetConfigDao.upsert(config)

    suspend fun deleteWidgetConfig(appWidgetId: Int) = widgetConfigDao.deleteById(appWidgetId)

    fun getSourceImagesSizeBytes(): Long {
        val dir = File(context.filesDir, "schedule_sources")
        if (!dir.exists()) return 0L
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private fun ScheduleWeekWithLessons.toDomain(
        confirmedAbbrMap: Map<String, String>,
        customColors: Map<String, String>
    ): ScheduleWeekModel {
        val mappedLessons = lessons
            .sortedWith(compareBy<LessonEntity> { it.date }.thenBy { it.startTime }.thenBy { it.pairNumber })
            .map { entity ->
                val expanded = SubjectCleaner.applyConfirmedAbbreviation(entity.originalSubject, confirmedAbbrMap)
                val normKey = SubjectCleaner.normalizeKey(entity.originalSubject)
                val resolvedColor = customColors[normKey] ?: entity.cellColorHex
                LessonItem(
                    id = entity.id,
                    date = entity.date,
                    pairNumber = entity.pairNumber,
                    startTime = entity.startTime,
                    endTime = entity.endTime,
                    originalSubject = entity.originalSubject,
                    displaySubject = expanded,
                    room = entity.room,
                    extraInfo = entity.extraInfo,
                    cellColorHex = resolvedColor,
                    confidence = entity.confidence,
                    sourceCropRect = entity.sourceCropRect
                )
            }
        return ScheduleWeekModel(
            id = week.id,
            academicYear = week.academicYear,
            weekNumber = week.weekNumber,
            startDate = week.startDate,
            endDate = week.endDate,
            groupName = week.groupName,
            sourceImagePath = week.sourceImagePath,
            importedAt = week.importedAt,
            lessons = mappedLessons,
            detectedDateColRect = week.detectedDateColRect,
            detectedTimeColRect = week.detectedTimeColRect,
            detectedGroupColRect = week.detectedGroupColRect,
            detectedHeaderRect = week.detectedHeaderRect
        )
    }
}
