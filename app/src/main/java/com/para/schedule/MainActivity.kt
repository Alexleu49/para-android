package com.para.schedule

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.para.schedule.ui.ParaViewModel
import com.para.schedule.ui.screens.ArchiveScreen
import com.para.schedule.ui.screens.ExportScreen
import com.para.schedule.ui.screens.ImportScreen
import com.para.schedule.ui.screens.OnboardingScreen
import com.para.schedule.ui.screens.ScheduleScreen
import com.para.schedule.ui.screens.SettingsScreen
import com.para.schedule.ui.screens.VerificationScreen
import com.para.schedule.ui.theme.ParaTheme

enum class ParaTab(val label: String) {
    SCHEDULE("Расписание"),
    IMPORT("Импорт"),
    ARCHIVE("Архив"),
    SETTINGS("Настройки")
}

class MainActivity : ComponentActivity() {

    private val viewModel: ParaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        val isShareImage = intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true
        val initialTab = when {
            isShareImage -> ParaTab.IMPORT
            intent?.getStringExtra(EXTRA_START_TAB) == "import" -> ParaTab.IMPORT
            intent?.getStringExtra(EXTRA_START_TAB) == "archive" -> ParaTab.ARCHIVE
            intent?.getStringExtra(EXTRA_START_TAB) == "settings" -> ParaTab.SETTINGS
            else -> ParaTab.SCHEDULE
        }
        val initialWeekMode = intent?.getBooleanExtra(EXTRA_OPEN_WEEK_MODE, false) ?: false

        setContent {
            ParaAppRoot(
                viewModel = viewModel,
                initialTab = initialTab,
                initialWeekMode = initialWeekMode
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val sharedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (sharedUri != null) {
                viewModel.stagePickedImage(sharedUri)
            }
        }
    }

    companion object {
        const val EXTRA_START_TAB = "extra_start_tab"
        const val EXTRA_OPEN_WEEK_MODE = "extra_open_week_mode"
    }
}

@Composable
private fun ParaAppRoot(
    viewModel: ParaViewModel,
    initialTab: ParaTab,
    initialWeekMode: Boolean
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val activeWeek by viewModel.activeOrSelectedWeek.collectAsStateWithLifecycle()
    val archivedWeeks by viewModel.allArchivedWeeks.collectAsStateWithLifecycle()
    val abbreviations by viewModel.abbreviations.collectAsStateWithLifecycle()
    val subjectColors by viewModel.subjectColors.collectAsStateWithLifecycle()
    val clock by viewModel.clockFlow.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val verificationDraft by viewModel.verificationDraft.collectAsStateWithLifecycle()
    val pendingDiff by viewModel.pendingDiff.collectAsStateWithLifecycle()
    val exportWeek by viewModel.exportTargetWeek.collectAsStateWithLifecycle()
    val shouldNavigateImport by viewModel.navigateToImportEvent.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(initialTab) }
    var showingExport by rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(shouldNavigateImport) {
        if (shouldNavigateImport) {
            showingExport = false
            currentTab = ParaTab.IMPORT
            viewModel.consumeNavigateToImportEvent()
        }
    }

    ParaTheme(
        themeMode = prefs.themeMode,
        useDynamicColors = prefs.useDynamicColors,
        accentHex = prefs.accentColorHex
    ) {
        when {
            !prefs.hasCompletedOnboarding -> {
                OnboardingScreen(
                    initialGroup = prefs.selectedGroup,
                    onContinue = { group -> viewModel.completeOnboarding(group) }
                )
            }

            verificationDraft != null -> {
                val draft = verificationDraft!!
                VerificationScreen(
                    draft = draft,
                    pendingDiff = pendingDiff,
                    onUpdateDraft = viewModel::updateDraft,
                    onUpdateLesson = viewModel::updateDraftLesson,
                    onDeleteLesson = viewModel::deleteDraftLesson,
                    onAddLesson = viewModel::addManualDraftLesson,
                    onReRunOcrForColumn = { path, colIdx ->
                        viewModel.dismissVerificationDraft()
                        currentTab = ParaTab.IMPORT
                        viewModel.startRecognition(path, null, colIdx)
                    },
                    onConfirmSave = {
                        viewModel.requestConfirmSaveDraft {
                            currentTab = ParaTab.SCHEDULE
                        }
                    },
                    onConfirmDiffReplace = {
                        viewModel.confirmReplaceWithDiff {
                            currentTab = ParaTab.SCHEDULE
                        }
                    },
                    onDismissDiff = viewModel::dismissDiffDialog,
                    onCancel = viewModel::dismissVerificationDraft
                )
            }

            showingExport && exportWeek != null -> {
                ExportScreen(
                    week = exportWeek!!,
                    prefs = prefs,
                    onBack = { showingExport = false }
                )
            }

            else -> {
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentTab == ParaTab.SCHEDULE,
                                onClick = { currentTab = ParaTab.SCHEDULE },
                                icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
                                label = { Text(ParaTab.SCHEDULE.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == ParaTab.IMPORT,
                                onClick = { currentTab = ParaTab.IMPORT },
                                icon = { Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null) },
                                label = { Text(ParaTab.IMPORT.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == ParaTab.ARCHIVE,
                                onClick = { currentTab = ParaTab.ARCHIVE },
                                icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                                label = { Text(ParaTab.ARCHIVE.label) }
                            )
                            NavigationBarItem(
                                selected = currentTab == ParaTab.SETTINGS,
                                onClick = { currentTab = ParaTab.SETTINGS },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                label = { Text(ParaTab.SETTINGS.label) }
                            )
                        }
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        when (currentTab) {
                            ParaTab.SCHEDULE -> ScheduleScreen(
                                prefs = prefs,
                                activeWeek = activeWeek,
                                nowDate = clock.first,
                                nowTime = clock.second,
                                initialWeekMode = initialWeekMode,
                                onOpenSettings = { currentTab = ParaTab.SETTINGS },
                                onQuickImport = { currentTab = ParaTab.IMPORT },
                                onOpenExport = { weekId ->
                                    viewModel.openExportForWeek(weekId)
                                    showingExport = true
                                },
                                onResetToCurrentWeek = { viewModel.selectExplicitWeek(null) }
                            )

                            ParaTab.IMPORT -> ImportScreen(
                                selectedGroup = prefs.selectedGroup,
                                importState = importState,
                                onPickUri = viewModel::stagePickedImage,
                                onUpdateCrop = viewModel::updateCropRect,
                                onStartOcr = viewModel::startRecognition,
                                onCancelOcr = viewModel::cancelRecognition,
                                onReset = viewModel::resetImportState
                            )

                            ParaTab.ARCHIVE -> ArchiveScreen(
                                weeks = archivedWeeks,
                                onOpenWeek = { weekId ->
                                    viewModel.selectExplicitWeek(weekId)
                                    currentTab = ParaTab.SCHEDULE
                                },
                                onEditWeek = { week ->
                                    viewModel.startEditingSavedWeek(week)
                                },
                                onExportWeek = { weekId ->
                                    viewModel.openExportForWeek(weekId)
                                    showingExport = true
                                },
                                onDeleteWeek = viewModel::deleteArchivedWeek
                            )

                            ParaTab.SETTINGS -> {
                                val knownSubjects = remember(archivedWeeks) {
                                    archivedWeeks.flatMap { it.lessons }
                                        .map { it.originalSubject }
                                        .distinct()
                                        .sorted()
                                }
                                SettingsScreen(
                                    prefs = prefs,
                                    abbreviations = abbreviations,
                                    subjectColors = subjectColors,
                                    knownSubjects = knownSubjects,
                                    sourceImagesSizeMb = viewModel.getSourceImagesSizeMb(),
                                    canUseExactAlarms = viewModel.canUseExactAlarms(),
                                    onChangeGroup = viewModel::updateSelectedGroup,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onDynamicColorsChange = viewModel::setDynamicColors,
                                    onAccentChange = viewModel::setAccentColor,
                                    onShowCompletedChange = viewModel::setShowCompleted,
                                    onAutoAdvanceChange = viewModel::setAutoAdvanceNextDay,
                                    onNotificationsEnabledChange = viewModel::setNotificationsEnabled,
                                    onToggleLeadMinute = viewModel::toggleNotifyLeadMinute,
                                    onNotifyBeforeFirstChange = viewModel::setNotifyBeforeFirst,
                                    onWidgetAppearanceChange = viewModel::setWidgetAppearance,
                                    onExportDefaultsChange = viewModel::setExportDefaults,
                                    onSaveAbbreviation = viewModel::saveAbbreviation,
                                    onDeleteAbbreviation = viewModel::deleteAbbreviation,
                                    onSetSubjectColor = viewModel::setSubjectColor,
                                    onDeleteAllSourceImages = viewModel::deleteAllSourceImages,
                                    onClearAllData = viewModel::clearAllAppData
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
