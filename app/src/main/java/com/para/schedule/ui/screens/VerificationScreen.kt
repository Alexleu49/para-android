package com.para.schedule.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.model.DraftLesson
import com.para.schedule.domain.model.NormalizedRect
import com.para.schedule.domain.model.ParsedScheduleDraft
import com.para.schedule.domain.model.ScheduleDiff
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerificationScreen(
    draft: ParsedScheduleDraft,
    pendingDiff: ScheduleDiff?,
    onUpdateDraft: ((ParsedScheduleDraft) -> ParsedScheduleDraft) -> Unit,
    onUpdateLesson: (String, (DraftLesson) -> DraftLesson) -> Unit,
    onDeleteLesson: (String) -> Unit,
    onAddLesson: (LocalDate) -> Unit,
    onReRunOcrForColumn: (String, Int?) -> Unit,
    onConfirmSave: () -> Unit,
    onConfirmDiffReplace: () -> Unit,
    onDismissDiff: () -> Unit,
    onCancel: () -> Unit
) {
    var editingLesson by remember { mutableStateOf<DraftLesson?>(null) }
    var inspectingLesson by remember { mutableStateOf<DraftLesson?>(null) }
    var showColumnSwitchDialog by remember { mutableStateOf(false) }

    val groupedByDate = remember(draft.lessons, draft.startDate, draft.endDate) {
        val map = draft.lessons.groupBy { it.date }.toMutableMap()
        var cur = draft.startDate
        while (!cur.isAfter(draft.endDate)) {
            if (!map.containsKey(cur)) map[cur] = emptyList()
            cur = cur.plusDays(1)
        }
        map.toSortedMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Проверка: ${draft.groupName}") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                    }
                },
                actions = {
                    if (draft.localSourceImagePath != null) {
                        IconButton(
                            onClick = {
                                onReRunOcrForColumn(draft.localSourceImagePath, draft.selectedColumnIndex)
                            }
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Повторить распознавание")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Отмена")
                    }
                    Button(
                        onClick = onConfirmSave,
                        modifier = Modifier.weight(1.5f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Сохранить (${draft.lessons.size})")
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = draft.groupName,
                                onValueChange = { valStr -> onUpdateDraft { it.copy(groupName = valStr) } },
                                label = { Text("Группа") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = draft.weekNumber.toString(),
                                onValueChange = { v ->
                                    v.toIntOrNull()?.let { wk -> onUpdateDraft { it.copy(weekNumber = wk) } }
                                },
                                label = { Text("Неделя") },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                        if (draft.detectedColumns.isNotEmpty() && draft.localSourceImagePath != null) {
                            TextButton(onClick = { showColumnSwitchDialog = true }) {
                                Text("Выбрать другой столбец группы из таблицы")
                            }
                        }
                    }
                }
            }

            if (draft.warnings.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            draft.warnings.forEach { warn ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(warn, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }

            groupedByDate.forEach { (date, lessons) ->
                item(key = "header_$date") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = DateTimeParser.formatDayWithDateRussian(date),
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = { onAddLesson(date) }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Добавить пару")
                        }
                    }
                }

                if (lessons.isEmpty()) {
                    item(key = "empty_$date") {
                        Text(
                            text = "Нет занятий",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                        )
                    }
                } else {
                    items(lessons.sortedBy { it.startTime }, key = { it.tempId }) { lesson ->
                        DraftLessonCard(
                            lesson = lesson,
                            hasSourceImage = draft.localSourceImagePath != null && lesson.sourceCropRect != null,
                            onEdit = { editingLesson = lesson },
                            onInspectCrop = { inspectingLesson = lesson },
                            onDelete = { onDeleteLesson(lesson.tempId) }
                        )
                    }
                }
            }
        }
    }

    editingLesson?.let { target ->
        EditLessonDialog(
            lesson = target,
            onDismiss = { editingLesson = null },
            onSave = { updated ->
                onUpdateLesson(target.tempId) { updated.copy(isUncertain = false) }
                editingLesson = null
            }
        )
    }

    inspectingLesson?.let { target ->
        val sourcePath = draft.localSourceImagePath
        val rect = target.sourceCropRect
        if (sourcePath != null && rect != null) {
            SourceCropDialog(
                imagePath = sourcePath,
                cropRect = rect,
                subject = target.originalSubject,
                onDismiss = { inspectingLesson = null }
            )
        }
    }

    if (showColumnSwitchDialog && draft.localSourceImagePath != null) {
        AlertDialog(
            onDismissRequest = { showColumnSwitchDialog = false },
            title = { Text("Выберите столбец группы") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    draft.detectedColumns.forEach { col ->
                        OutlinedButton(
                            onClick = {
                                showColumnSwitchDialog = false
                                onReRunOcrForColumn(draft.localSourceImagePath, col.columnIndex)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${col.normalizedName} (${col.rawHeaderText})")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showColumnSwitchDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (pendingDiff != null) {
        DiffConfirmationDialog(
            diff = pendingDiff,
            onDismiss = onDismissDiff,
            onConfirm = onConfirmDiffReplace
        )
    }
}

@Composable
private fun DraftLessonCard(
    lesson: DraftLesson,
    hasSourceImage: Boolean,
    onEdit: () -> Unit,
    onInspectCrop: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        border = if (lesson.isUncertain) BorderStroke(1.5.dp, MaterialTheme.colorScheme.error) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (lesson.isUncertain) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lesson.originalSubject,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${lesson.pairNumber} пара • ${DateTimeParser.formatTimeRange(lesson.startTime, lesson.endTime)}" +
                        (lesson.room?.let { " • $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (lesson.isUncertain) {
                    Text(
                        text = "Низкая уверенность OCR (${(lesson.confidence * 100).roundToInt()}%) — проверьте",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (hasSourceImage) {
                IconButton(onClick = onInspectCrop) {
                    Icon(Icons.Rounded.ImageSearch, contentDescription = "Фрагмент фото")
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = "Редактировать")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "Удалить")
            }
        }
    }
}

@Composable
private fun EditLessonDialog(
    lesson: DraftLesson,
    onDismiss: () -> Unit,
    onSave: (DraftLesson) -> Unit
) {
    var subject by remember { mutableStateOf(lesson.originalSubject) }
    var startStr by remember { mutableStateOf(DateTimeParser.formatTime(lesson.startTime)) }
    var endStr by remember { mutableStateOf(DateTimeParser.formatTime(lesson.endTime)) }
    var dateStr by remember { mutableStateOf(lesson.date.toString()) }
    var room by remember { mutableStateOf(lesson.room.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редактировать пару") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Название предмета") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startStr,
                        onValueChange = { startStr = it },
                        label = { Text("Начало (ЧЧ:ММ)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endStr,
                        onValueChange = { endStr = it },
                        label = { Text("Конец (ЧЧ:ММ)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = dateStr,
                    onValueChange = { dateStr = it },
                    label = { Text("Дата (ГГГГ-ММ-ДД)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Кабинет (необязательно)") },
                    singleLine = true
                )
                errorMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedStart = runCatching { LocalTime.parse(startStr.trim()) }.getOrNull()
                    val parsedEnd = runCatching { LocalTime.parse(endStr.trim()) }.getOrNull()
                    val parsedDate = runCatching { LocalDate.parse(dateStr.trim()) }.getOrNull()
                    when {
                        subject.isBlank() -> errorMsg = "Введите название предмета"
                        parsedStart == null || parsedEnd == null || !parsedEnd.isAfter(parsedStart) ->
                            errorMsg = "Проверьте время начала и окончания (формат ЧЧ:ММ)"
                        parsedDate == null -> errorMsg = "Проверьте дату (формат ГГГГ-ММ-ДД)"
                        else -> onSave(
                            lesson.copy(
                                originalSubject = subject.trim(),
                                startTime = parsedStart,
                                endTime = parsedEnd,
                                date = parsedDate,
                                room = room.trim().ifBlank { null }
                            )
                        )
                    }
                }
            ) {
                Text("Применить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun SourceCropDialog(
    imagePath: String,
    cropRect: NormalizedRect,
    subject: String,
    onDismiss: () -> Unit
) {
    val cropBmp = remember(imagePath, cropRect) {
        val full = BitmapFactory.decodeFile(imagePath) ?: return@remember null
        try {
            val l = (cropRect.left * full.width).roundToInt().coerceIn(0, full.width - 10)
            val t = (cropRect.top * full.height).roundToInt().coerceIn(0, full.height - 10)
            val r = (cropRect.right * full.width).roundToInt().coerceIn(l + 10, full.width)
            val b = (cropRect.bottom * full.height).roundToInt().coerceIn(t + 10, full.height)
            Bitmap.createBitmap(full, l, t, r - l, b - t)
        } finally {
            full.recycle()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Фрагмент исходного фото") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Распознано как: $subject", fontWeight = FontWeight.Medium)
                if (cropBmp != null) {
                    Image(
                        bitmap = cropBmp.asImageBitmap(),
                        contentDescription = "Фрагмент ячейки",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}

@Composable
private fun DiffConfirmationDialog(
    diff: ScheduleDiff,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (diff.isExactDuplicate) "Расписание уже сохранено"
                else "Обнаружены изменения недели"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (diff.isExactDuplicate) {
                    Text("Новое расписание полностью совпадает с уже сохранённой версией. Дубликат не будет создан.")
                } else {
                    Text("Сравнение с текущей сохранённой версией:")
                    if (diff.added.isNotEmpty()) Text("• Добавлено пар: ${diff.added.size}")
                    if (diff.removed.isNotEmpty()) Text("• Удалено пар: ${diff.removed.size}")
                    if (diff.subjectChanged.isNotEmpty()) Text("• Изменено предметов: ${diff.subjectChanged.size}")
                    if (diff.timeChanged.isNotEmpty()) Text("• Изменено времени: ${diff.timeChanged.size}")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Заменить сохранённое расписание новой версией?")
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(if (diff.isExactDuplicate) "Понятно" else "Заменить")
            }
        },
        dismissButton = {
            if (!diff.isExactDuplicate) {
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}
