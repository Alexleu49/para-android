package com.para.schedule.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.para.schedule.BuildConfig
import com.para.schedule.data.local.entity.AbbreviationEntity
import com.para.schedule.data.local.entity.SubjectColorEntity
import com.para.schedule.data.preferences.AppThemeMode
import com.para.schedule.data.preferences.ExportAspectRatio
import com.para.schedule.data.preferences.ExportLayoutMode
import com.para.schedule.data.preferences.ExportThemeMode
import com.para.schedule.data.preferences.UserPreferences
import com.para.schedule.widget.DayScheduleWidgetProvider
import com.para.schedule.widget.NextLessonWidgetProvider
import com.para.schedule.widget.WeekScheduleWidgetProvider
import com.para.schedule.widget.WidgetUpdater
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: UserPreferences,
    abbreviations: List<AbbreviationEntity>,
    subjectColors: List<SubjectColorEntity>,
    knownSubjects: List<String>,
    sourceImagesSizeMb: Float,
    canUseExactAlarms: Boolean,
    onChangeGroup: (String) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onDynamicColorsChange: (Boolean) -> Unit,
    onAccentChange: (String) -> Unit,
    onShowCompletedChange: (Boolean) -> Unit,
    onAutoAdvanceChange: (Boolean) -> Unit,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onToggleLeadMinute: (Int) -> Unit,
    onNotifyBeforeFirstChange: (Boolean) -> Unit,
    onWidgetAppearanceChange: (AppThemeMode, String, Int) -> Unit,
    onExportDefaultsChange: (ExportLayoutMode, ExportThemeMode, ExportAspectRatio, Float) -> Unit,
    onSaveAbbreviation: (String, String, Boolean, Long) -> Unit,
    onDeleteAbbreviation: (Long) -> Unit,
    onSetSubjectColor: (String, String) -> Unit,
    onDeleteAllSourceImages: () -> Unit,
    onClearAllData: () -> Unit
) {
    val context = LocalContext.current
    var showGroupDialog by remember { mutableStateOf(false) }
    var showAbbrDialog by remember { mutableStateOf(false) }
    var showSubjectColorsDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onNotificationsEnabledChange(true)
        } else {
            Toast.makeText(context, "Разрешение на уведомления не выдано", Toast.LENGTH_SHORT).show()
        }
    }

    val accentPalette = listOf("#3B66F5", "#0E8A73", "#7B4CE2", "#D95D39", "#C23B72")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Настройки", style = MaterialTheme.typography.headlineSmall)
        }

        // 1. Academic Group
        item {
            SettingsCard("Учебная группа") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(prefs.selectedGroup, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Используется для распознавания и виджетов",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showGroupDialog = true }) {
                        Text("Изменить")
                    }
                }
            }
        }

        // 2. Theme & Colors
        item {
            SettingsCard("Внешний вид") {
                Text("Тема оформления", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AppThemeMode.SYSTEM to "Системная",
                        AppThemeMode.LIGHT to "Светлая",
                        AppThemeMode.DARK to "Тёмная",
                        AppThemeMode.AMOLED to "AMOLED"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(label) }
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Динамические цвета Material You")
                            Text(
                                "Палитра на основе обоев Android",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = prefs.useDynamicColors, onCheckedChange = onDynamicColorsChange)
                    }
                }

                Text("Акцентный цвет", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    accentPalette.forEach { hex ->
                        val color = Color(android.graphics.Color.parseColor(hex))
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (prefs.accentColorHex.equals(hex, ignoreCase = true)) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape
                                )
                                .clickable { onAccentChange(hex) }
                        )
                    }
                }
            }
        }

        // 3. Schedule Behavior & Dictionaries
        item {
            SettingsCard("Расписание и словари") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Показывать завершённые пары")
                    Switch(checked = prefs.showCompletedLessons, onCheckedChange = onShowCompletedChange)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Автопереход на следующий день")
                        Text(
                            "Для виджета дня после окончания всех пар",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = prefs.autoAdvanceNextDay, onCheckedChange = onAutoAdvanceChange)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { showAbbrDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сокращения (${abbreviations.count { it.isUserConfirmed }})")
                    }
                    OutlinedButton(
                        onClick = { showSubjectColorsDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Цвета предметов")
                    }
                }
            }
        }

        // 4. Notifications
        item {
            SettingsCard("Уведомления о парах") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Напоминания о начале пар")
                        Text(
                            "По умолчанию выключены",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.notificationsEnabled,
                        onCheckedChange = { enable ->
                            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onNotificationsEnabledChange(enable)
                            }
                        }
                    )
                }

                if (prefs.notificationsEnabled) {
                    Text("Напомнить заранее", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30).forEach { min ->
                            FilterChip(
                                selected = prefs.notifyLeadMinutes.contains(min),
                                onClick = { onToggleLeadMinute(min) },
                                label = { Text("За $min мин") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Уведомление перед первой парой (45 мин)")
                        Switch(
                            checked = prefs.notifyBeforeFirstLesson,
                            onCheckedChange = onNotifyBeforeFirstChange
                        )
                    }

                    if (!canUseExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Text(
                            text = "Точные будильники ограничены системой Android — используется энергосберегающий запасной режим.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    android.net.Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        ) {
                            Text("Разрешить точные будильники в системе")
                        }
                    }
                }
            }
        }

        // 5. Desktop Widgets
        item {
            var widgetAlpha by remember(prefs.widgetDefaultAlpha) {
                mutableFloatStateOf(prefs.widgetDefaultAlpha.toFloat())
            }
            SettingsCard("Виджеты рабочего стола") {
                Text("Тема виджетов", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AppThemeMode.SYSTEM to "Система",
                        AppThemeMode.LIGHT to "Светлая",
                        AppThemeMode.DARK to "Тёмная",
                        AppThemeMode.AMOLED to "AMOLED"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.widgetDefaultTheme == mode,
                            onClick = {
                                onWidgetAppearanceChange(mode, prefs.widgetDefaultBackgroundHex, widgetAlpha.roundToInt())
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Text(
                    "Непрозрачность фона: ${(widgetAlpha / 255f * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = widgetAlpha,
                    onValueChange = { widgetAlpha = it },
                    onValueChangeFinished = {
                        onWidgetAppearanceChange(
                            prefs.widgetDefaultTheme,
                            prefs.widgetDefaultBackgroundHex,
                            widgetAlpha.roundToInt()
                        )
                    },
                    valueRange = 80f..255f
                )

                Text("Добавить системный виджет на экран", style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WidgetPinButton("Добавить «Ближайшая пара» (2×2)") {
                        pinOrNotify(context, NextLessonWidgetProvider::class.java)
                    }
                    WidgetPinButton("Добавить «Расписание на день» (4×3)") {
                        pinOrNotify(context, DayScheduleWidgetProvider::class.java)
                    }
                    WidgetPinButton("Добавить «Расписание на неделю» (4×4)") {
                        pinOrNotify(context, WeekScheduleWidgetProvider::class.java)
                    }
                }
            }
        }

        // 6. Export defaults
        item {
            SettingsCard("Параметры экспорта PNG") {
                Text("Формат по умолчанию", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = prefs.exportAspectRatio == ratio,
                            onClick = {
                                onExportDefaultsChange(
                                    prefs.exportLayoutMode,
                                    prefs.exportThemeMode,
                                    ratio,
                                    prefs.exportTextScale
                                )
                            },
                            label = { Text(ratio.label) }
                        )
                    }
                }
            }
        }

        // 7. Storage & Clear Data
        item {
            SettingsCard("Хранилище и данные") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Сохранённые исходные фото")
                        Text(
                            "Занято: ${String.format("%.1f", sourceImagesSizeMb)} МБ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        onDeleteAllSourceImages()
                        Toast.makeText(context, "Исходные фото удалены", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Очистить фото")
                    }
                }

                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Сбросить все данные приложения", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // 8. About
        item {
            SettingsCard("О приложении") {
                Text("Para — Расписание занятий", fontWeight = FontWeight.SemiBold)
                Text(
                    "Версия ${BuildConfig.VERSION_NAME} • Локальное распознавание таблиц (Tesseract OCR) • 100% офлайн, без рекламы и серверов.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showGroupDialog) {
        GroupPickerDialog(
            currentGroup = prefs.selectedGroup,
            onDismiss = { showGroupDialog = false },
            onConfirm = { newGroup ->
                onChangeGroup(newGroup)
                showGroupDialog = false
            }
        )
    }

    if (showAbbrDialog) {
        AbbreviationsDialog(
            items = abbreviations,
            onDismiss = { showAbbrDialog = false },
            onSave = onSaveAbbreviation,
            onDelete = onDeleteAbbreviation
        )
    }

    if (showSubjectColorsDialog) {
        SubjectColorsDialog(
            knownSubjects = knownSubjects,
            savedColors = subjectColors,
            onDismiss = { showSubjectColorsDialog = false },
            onSetColor = onSetSubjectColor
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Очистить все данные?") },
            text = { Text("Все расписания, архив, фото и настройки будут удалены без возможности восстановления.") },
            confirmButton = {
                Button(onClick = {
                    onClearAllData()
                    showClearConfirm = false
                }) {
                    Text("Удалить всё")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun WidgetPinButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.Rounded.Widgets, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(label)
    }
}

private fun pinOrNotify(context: android.content.Context, providerClass: Class<*>) {
    val ok = WidgetUpdater.requestPinWidget(context, providerClass)
    if (!ok) {
        Toast.makeText(
            context,
            "Ваш лаунчер не поддерживает автозакрепление — добавьте виджет через меню рабочего стола.",
            Toast.LENGTH_LONG
        ).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupPickerDialog(
    currentGroup: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentGroup) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выбор учебной группы") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.uppercase() },
                    label = { Text("Группа") },
                    singleLine = true
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UserPreferences.KNOWN_GROUPS.forEach { g ->
                        FilterChip(
                            selected = text.equals(g, ignoreCase = true),
                            onClick = { text = g },
                            label = { Text(g) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { if (text.isNotBlank()) onConfirm(text) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun AbbreviationsDialog(
    items: List<AbbreviationEntity>,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, Long) -> Unit,
    onDelete: (Long) -> Unit
) {
    var shortInput by remember { mutableStateOf("") }
    var fullInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Словарь сокращений") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Включите переключатель только для подтверждённых расшифровок.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = shortInput,
                        onValueChange = { shortInput = it },
                        label = { Text("Кратко") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fullInput,
                        onValueChange = { fullInput = it },
                        label = { Text("Полностью") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                    IconButton(
                        onClick = {
                            if (shortInput.isNotBlank() && fullInput.isNotBlank()) {
                                onSave(shortInput, fullInput, true, 0L)
                                shortInput = ""
                                fullInput = ""
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Добавить")
                    }
                }

                LazyColumn(modifier = Modifier.height(240.dp)) {
                    items(items.size) { idx ->
                        val item = items[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.shortForm, fontWeight = FontWeight.SemiBold)
                                Text(
                                    item.fullForm,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = item.isUserConfirmed,
                                onCheckedChange = { checked ->
                                    onSave(item.shortForm, item.fullForm, checked, item.id)
                                }
                            )
                            IconButton(onClick = { onDelete(item.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Удалить")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Готово") }
        }
    )
}

@Composable
private fun SubjectColorsDialog(
    knownSubjects: List<String>,
    savedColors: List<SubjectColorEntity>,
    onDismiss: () -> Unit,
    onSetColor: (String, String) -> Unit
) {
    val swatches = listOf("#3B66F5", "#0E8A73", "#E6A100", "#D95D39", "#7B4CE2", "#C23B72")
    val colorMap = remember(savedColors) { savedColors.associate { it.subjectNormalized to it.colorHex } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Цвета предметов") },
        text = {
            if (knownSubjects.isEmpty()) {
                Text("Загрузите расписание, чтобы настроить цвета отдельных предметов.")
            } else {
                LazyColumn(
                    modifier = Modifier.height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(knownSubjects.size) { idx ->
                        val subject = knownSubjects[idx]
                        val currentHex = colorMap[subject.trim().lowercase()]
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(subject, fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                swatches.forEach { hex ->
                                    val c = Color(android.graphics.Color.parseColor(hex))
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(
                                                width = if (currentHex.equals(hex, ignoreCase = true)) 2.5.dp else 0.dp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                shape = CircleShape
                                            )
                                            .clickable { onSetColor(subject, hex) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}
