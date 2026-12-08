package com.para.schedule.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.para.schedule.ParaApplication
import com.para.schedule.data.local.entity.AbbreviationEntity
import com.para.schedule.data.local.entity.SubjectColorEntity
import com.para.schedule.data.preferences.AppThemeMode
import com.para.schedule.data.preferences.ExportAspectRatio
import com.para.schedule.data.preferences.ExportLayoutMode
import com.para.schedule.data.preferences.ExportThemeMode
import com.para.schedule.data.preferences.UserPreferences
import com.para.schedule.domain.logic.GroupNormalizer
import com.para.schedule.domain.logic.ScheduleStatusCalculator
import com.para.schedule.domain.model.DetectedGroupColumn
import com.para.schedule.domain.model.DraftLesson
import com.para.schedule.domain.model.NormalizedRect
import com.para.schedule.domain.model.OcrOutcome
import com.para.schedule.domain.model.OcrProgress
import com.para.schedule.domain.model.ParsedScheduleDraft
import com.para.schedule.domain.model.ScheduleDiff
import com.para.schedule.domain.model.ScheduleWeekModel
import com.para.schedule.ocr.ImagePreprocessor
import com.para.schedule.ocr.ScheduleOcrPipeline
import com.para.schedule.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

sealed interface ImportUiState {
    data object Idle : ImportUiState
    data class ImageReady(
        val localImagePath: String,
        val cropRect: NormalizedRect = NormalizedRect(0f, 0f, 1f, 1f)
    ) : ImportUiState

    data class Processing(
        val progress: OcrProgress
    ) : ImportUiState

    data class NeedsColumnSelection(
        val columns: List<DetectedGroupColumn>,
        val targetGroup: String,
        val localImagePath: String,
        val cropRect: NormalizedRect?
    ) : ImportUiState

    data class Error(
        val message: String,
        val suggestedAction: String,
        val localImagePath: String? = null
    ) : ImportUiState
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ParaViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as ParaApplication).container
    private val prefsRepo = container.preferencesRepository
    private val scheduleRepo = container.scheduleRepository
    private val ocrPipeline = container.ocrPipeline
    private val alarmScheduler = container.alarmScheduler

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val weeksForCurrentGroup: StateFlow<List<ScheduleWeekModel>> = preferences
        .flatMapLatest { prefs -> scheduleRepo.observeWeeksForGroup(prefs.selectedGroup) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allArchivedWeeks: StateFlow<List<ScheduleWeekModel>> = scheduleRepo.observeAllWeeks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val abbreviations: StateFlow<List<AbbreviationEntity>> = scheduleRepo.observeAbbreviations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subjectColors: StateFlow<List<SubjectColorEntity>> = scheduleRepo.observeSubjectColors()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clockFlow: StateFlow<Pair<LocalDate, LocalTime>> = flow {
        while (true) {
            emit(LocalDate.now() to LocalTime.now())
            delay(15_000L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalDate.now() to LocalTime.now())

    private val _selectedArchiveWeekId = MutableStateFlow<Long?>(null)
    val activeOrSelectedWeek: StateFlow<ScheduleWeekModel?> = combine(
        weeksForCurrentGroup,
        allArchivedWeeks,
        _selectedArchiveWeekId,
        clockFlow
    ) { groupWeeks, allWeeks, explicitId, (today, _) ->
        if (explicitId != null) {
            allWeeks.firstOrNull { it.id == explicitId }
                ?: ScheduleStatusCalculator.resolveActiveWeek(groupWeeks, today)
        } else {
            ScheduleStatusCalculator.resolveActiveWeek(groupWeeks, today)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _importState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val importState: StateFlow<ImportUiState> = _importState

    private val _verificationDraft = MutableStateFlow<ParsedScheduleDraft?>(null)
    val verificationDraft: StateFlow<ParsedScheduleDraft?> = _verificationDraft

    private val _pendingDiff = MutableStateFlow<ScheduleDiff?>(null)
    val pendingDiff: StateFlow<ScheduleDiff?> = _pendingDiff

    private val _exportTargetWeekId = MutableStateFlow<Long?>(null)
    val exportTargetWeek: StateFlow<ScheduleWeekModel?> = combine(
        activeOrSelectedWeek,
        allArchivedWeeks,
        _exportTargetWeekId
    ) { active, all, id ->
        if (id != null) all.firstOrNull { it.id == id } ?: active else active
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _navigateToImportEvent = MutableStateFlow(false)
    val navigateToImportEvent: StateFlow<Boolean> = _navigateToImportEvent

    private var ocrJob: Job? = null

    fun consumeNavigateToImportEvent() {
        _navigateToImportEvent.value = false
    }

    fun selectExplicitWeek(weekId: Long?) {
        _selectedArchiveWeekId.value = weekId
    }

    fun openExportForWeek(weekId: Long?) {
        _exportTargetWeekId.value = weekId
    }

    fun completeOnboarding(group: String) {
        viewModelScope.launch {
            prefsRepo.completeOnboarding(GroupNormalizer.normalize(group))
            WidgetUpdater.updateAllWidgets(getApplication())
        }
    }

    fun updateSelectedGroup(group: String) {
        viewModelScope.launch {
            val normalized = GroupNormalizer.normalize(group)
            prefsRepo.setSelectedGroup(normalized)
            _selectedArchiveWeekId.value = null
            alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
            WidgetUpdater.updateAllWidgets(getApplication())
        }
    }

    fun stagePickedImage(uri: Uri) {
        _navigateToImportEvent.value = true
        viewModelScope.launch {
            _importState.value = ImportUiState.Processing(
                OcrProgress(
                    com.para.schedule.domain.model.OcrStage.PREPARING_IMAGE,
                    0.05f,
                    "Копирование изображения"
                )
            )
            try {
                val localPath = withContext(Dispatchers.IO) {
                    ImagePreprocessor.copyUriToInternalStorage(getApplication(), uri)
                }
                _importState.value = ImportUiState.ImageReady(localImagePath = localPath)
            } catch (t: Throwable) {
                _importState.value = ImportUiState.Error(
                    message = "Не удалось открыть изображение: ${t.localizedMessage ?: "ошибка файла"}",
                    suggestedAction = "Выберите файл JPEG, PNG или WEBP из галереи."
                )
            }
        }
    }

    fun updateCropRect(cropRect: NormalizedRect) {
        val current = _importState.value as? ImportUiState.ImageReady ?: return
        _importState.value = current.copy(cropRect = cropRect)
    }

    fun startRecognition(
        localPath: String,
        cropRect: NormalizedRect? = null,
        forcedColumnIndex: Int? = null
    ) {
        ocrJob?.cancel()
        ocrJob = viewModelScope.launch {
            val targetGroup = preferences.value.selectedGroup
            val effectiveCrop = cropRect?.takeUnless {
                it.left <= 0.01f && it.top <= 0.01f && it.right >= 0.99f && it.bottom >= 0.99f
            }
            val outcome = ocrPipeline.processImage(
                imageUri = null,
                targetGroup = targetGroup,
                override = ScheduleOcrPipeline.ManualOverrideParams(
                    cropRect = effectiveCrop,
                    forcedColumnIndex = forcedColumnIndex,
                    existingLocalPath = localPath
                ),
                onProgress = { progress ->
                    _importState.value = ImportUiState.Processing(progress)
                }
            )

            when (outcome) {
                is OcrOutcome.Success -> {
                    _verificationDraft.value = outcome.draft
                    _importState.value = ImportUiState.Idle
                }
                is OcrOutcome.NeedsGroupSelection -> {
                    _importState.value = ImportUiState.NeedsColumnSelection(
                        columns = outcome.columns,
                        targetGroup = outcome.targetGroup,
                        localImagePath = outcome.localSourceImagePath ?: localPath,
                        cropRect = effectiveCrop
                    )
                }
                is OcrOutcome.Failure -> {
                    _importState.value = ImportUiState.Error(
                        message = outcome.message,
                        suggestedAction = outcome.suggestedAction,
                        localImagePath = outcome.localSourceImagePath ?: localPath
                    )
                }
            }
        }
    }

    fun cancelRecognition() {
        ocrJob?.cancel()
        ocrJob = null
        _importState.value = ImportUiState.Idle
    }

    fun resetImportState() {
        _importState.value = ImportUiState.Idle
    }

    fun updateDraft(transform: (ParsedScheduleDraft) -> ParsedScheduleDraft) {
        val current = _verificationDraft.value ?: return
        _verificationDraft.value = transform(current)
    }

    fun updateDraftLesson(tempId: String, transform: (DraftLesson) -> DraftLesson) {
        updateDraft { draft ->
            draft.copy(
                lessons = draft.lessons.map { if (it.tempId == tempId) transform(it) else it }
            )
        }
    }

    fun deleteDraftLesson(tempId: String) {
        updateDraft { draft ->
            draft.copy(lessons = draft.lessons.filterNot { it.tempId == tempId })
        }
    }

    fun addManualDraftLesson(date: LocalDate) {
        val current = _verificationDraft.value ?: return
        val existingOnDay = current.lessons.filter { it.date == date }
        val nextPair = (existingOnDay.maxOfOrNull { it.pairNumber } ?: 0) + 1
        val newLesson = DraftLesson(
            tempId = UUID.randomUUID().toString(),
            date = date,
            pairNumber = nextPair,
            startTime = LocalTime.of(8, 0).plusMinutes((nextPair - 1) * 90L),
            endTime = LocalTime.of(9, 20).plusMinutes((nextPair - 1) * 90L),
            originalSubject = "Новый предмет",
            rawOcrText = "",
            confidence = 1f,
            isUncertain = false
        )
        _verificationDraft.value = current.copy(lessons = current.lessons + newLesson)
    }

    fun startEditingSavedWeek(week: ScheduleWeekModel) {
        val draftLessons = week.lessons.map { l ->
            DraftLesson(
                tempId = UUID.randomUUID().toString(),
                date = l.date,
                pairNumber = l.pairNumber,
                startTime = l.startTime,
                endTime = l.endTime,
                originalSubject = l.originalSubject,
                rawOcrText = l.originalSubject,
                room = l.room,
                extraInfo = l.extraInfo,
                cellColorHex = l.cellColorHex,
                confidence = l.confidence ?: 1f,
                isUncertain = false,
                sourceCropRect = NormalizedRect.decode(l.sourceCropRect)
            )
        }
        _verificationDraft.value = ParsedScheduleDraft(
            academicYear = week.academicYear,
            weekNumber = week.weekNumber,
            startDate = week.startDate,
            endDate = week.endDate,
            groupName = week.groupName,
            detectedColumns = emptyList(),
            selectedColumnIndex = 0,
            lessons = draftLessons,
            warnings = emptyList(),
            localSourceImagePath = week.sourceImagePath,
            dateColRect = NormalizedRect.decode(week.detectedDateColRect),
            timeColRect = NormalizedRect.decode(week.detectedTimeColRect),
            groupColRect = NormalizedRect.decode(week.detectedGroupColRect),
            headerRect = NormalizedRect.decode(week.detectedHeaderRect)
        )
    }

    fun dismissVerificationDraft() {
        _verificationDraft.value = null
        _pendingDiff.value = null
    }

    fun requestConfirmSaveDraft(onSaved: () -> Unit) {
        val draft = _verificationDraft.value ?: return
        viewModelScope.launch {
            val diff = scheduleRepo.checkExistingWeekDiff(draft)
            if (diff != null) {
                _pendingDiff.value = diff
            } else {
                saveDraftInternal(draft, replaceExistingId = null, onSaved = onSaved)
            }
        }
    }

    fun confirmReplaceWithDiff(onSaved: () -> Unit) {
        val draft = _verificationDraft.value ?: return
        val diff = _pendingDiff.value ?: return
        viewModelScope.launch {
            if (diff.isExactDuplicate) {
                _pendingDiff.value = null
                _verificationDraft.value = null
                onSaved()
            } else {
                saveDraftInternal(draft, replaceExistingId = diff.existingWeekId, onSaved = onSaved)
            }
        }
    }

    fun dismissDiffDialog() {
        _pendingDiff.value = null
    }

    private suspend fun saveDraftInternal(
        draft: ParsedScheduleDraft,
        replaceExistingId: Long?,
        onSaved: () -> Unit
    ) {
        val savedId = scheduleRepo.saveDraft(draft, replaceExistingWeekId = replaceExistingId)
        _selectedArchiveWeekId.value = savedId
        _pendingDiff.value = null
        _verificationDraft.value = null
        alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
        WidgetUpdater.updateAllWidgets(getApplication())
        onSaved()
    }

    fun deleteArchivedWeek(weekId: Long) {
        viewModelScope.launch {
            scheduleRepo.deleteWeek(weekId)
            if (_selectedArchiveWeekId.value == weekId) {
                _selectedArchiveWeekId.value = null
            }
            alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
            WidgetUpdater.updateAllWidgets(getApplication())
        }
    }

    fun deleteSourceImage(weekId: Long) {
        viewModelScope.launch {
            scheduleRepo.deleteSourceImageForWeek(weekId)
        }
    }

    fun deleteAllSourceImages() {
        viewModelScope.launch {
            scheduleRepo.deleteAllSourceImages()
        }
    }

    fun getSourceImagesSizeMb(): Float = scheduleRepo.getSourceImagesSizeBytes() / (1024f * 1024f)

    // Settings actions
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setDynamicColors(enabled: Boolean) = viewModelScope.launch { prefsRepo.setDynamicColors(enabled) }
    fun setAccentColor(hex: String) = viewModelScope.launch {
        prefsRepo.setAccentColorHex(hex)
        WidgetUpdater.updateAllWidgets(getApplication())
    }
    fun setShowCompleted(show: Boolean) = viewModelScope.launch { prefsRepo.setShowCompletedLessons(show) }
    fun setAutoAdvanceNextDay(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setAutoAdvanceNextDay(enabled)
        WidgetUpdater.updateAllWidgets(getApplication())
    }
    fun setNotificationsEnabled(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setNotificationsEnabled(enabled)
        alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
    }
    fun toggleNotifyLeadMinute(minute: Int) = viewModelScope.launch {
        prefsRepo.toggleNotifyLeadMinute(minute)
        alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
    }
    fun setNotifyBeforeFirst(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setNotifyBeforeFirstLesson(enabled)
        alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
    }
    fun setWidgetAppearance(theme: AppThemeMode, bgHex: String, alpha: Int) = viewModelScope.launch {
        prefsRepo.setWidgetAppearance(theme, bgHex, alpha)
        WidgetUpdater.updateAllWidgets(getApplication())
    }
    fun setExportDefaults(
        layout: ExportLayoutMode,
        theme: ExportThemeMode,
        aspect: ExportAspectRatio,
        scale: Float
    ) = viewModelScope.launch {
        prefsRepo.setExportDefaults(layout, theme, aspect, scale)
    }

    fun saveAbbreviation(shortForm: String, fullForm: String, confirmed: Boolean, id: Long = 0L) {
        viewModelScope.launch {
            scheduleRepo.saveAbbreviation(shortForm, fullForm, confirmed, id)
            WidgetUpdater.updateAllWidgets(getApplication())
        }
    }

    fun deleteAbbreviation(id: Long) = viewModelScope.launch {
        scheduleRepo.deleteAbbreviation(id)
        WidgetUpdater.updateAllWidgets(getApplication())
    }

    fun setSubjectColor(subject: String, hex: String) = viewModelScope.launch {
        scheduleRepo.setSubjectColor(subject, hex)
        WidgetUpdater.updateAllWidgets(getApplication())
    }

    fun clearAllAppData() = viewModelScope.launch {
        scheduleRepo.clearAllData()
        prefsRepo.resetAll()
        alarmScheduler.rescheduleAll(prefsRepo.getPreferencesOnce())
        WidgetUpdater.updateAllWidgets(getApplication())
    }

    fun canUseExactAlarms(): Boolean = alarmScheduler.canUseExactAlarms()
}
