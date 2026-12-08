package com.para.schedule.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ZoomInMap
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.para.schedule.domain.model.NormalizedRect
import com.para.schedule.ui.ImportUiState

@Composable
fun ImportScreen(
    selectedGroup: String,
    importState: ImportUiState,
    onPickUri: (android.net.Uri) -> Unit,
    onUpdateCrop: (NormalizedRect) -> Unit,
    onStartOcr: (String, NormalizedRect?, Int?) -> Unit,
    onCancelOcr: () -> Unit,
    onReset: () -> Unit
) {
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Импорт расписания", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Изображение обрабатывается локально на устройстве без интернета. Целевая группа: $selectedGroup",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        when (importState) {
            is ImportUiState.Idle -> {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        Text(
                            text = "Выберите фото таблицы расписания",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Поддерживаются JPEG, PNG и WEBP. Вы также можете отправить фото в Para через системную кнопку «Поделиться».",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Выбрать из галереи")
                        }
                    }
                }
            }

            is ImportUiState.ImageReady -> {
                ImageReadyPreview(
                    state = importState,
                    onUpdateCrop = onUpdateCrop,
                    onPickAnother = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onRecognize = { onStartOcr(importState.localImagePath, importState.cropRect, null) }
                )
            }

            is ImportUiState.Processing -> {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = importState.progress.stage.titleRu,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${(importState.progress.fraction * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { importState.progress.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        if (importState.progress.detail.isNotBlank()) {
                            Text(
                                text = importState.progress.detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelOcr,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Отменить обработку")
                        }
                    }
                }
            }

            is ImportUiState.NeedsColumnSelection -> {
                ManualColumnSelectorCard(
                    state = importState,
                    onSelectColumn = { colIdx ->
                        onStartOcr(importState.localImagePath, importState.cropRect, colIdx)
                    },
                    onCancel = onReset
                )
            }

            is ImportUiState.Error -> {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "Не удалось распознать",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Text(
                            text = importState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = importState.suggestedAction,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (importState.localImagePath != null) {
                                Button(
                                    onClick = { onStartOcr(importState.localImagePath, null, null) }
                                ) {
                                    Text("Повторить")
                                }
                            }
                            OutlinedButton(onClick = onReset) {
                                Text("Выбрать другое фото")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageReadyPreview(
    state: ImportUiState.ImageReady,
    onUpdateCrop: (NormalizedRect) -> Unit,
    onPickAnother: () -> Unit,
    onRecognize: () -> Unit
) {
    val bitmap = remember(state.localImagePath) {
        BitmapFactory.decodeFile(state.localImagePath)
    }
    var showCropControls by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    if (bitmap != null) {
        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio.coerceIn(0.6f, 2.0f))
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        if (scale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Предпросмотр таблицы расписания",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            )
            if (showCropControls) {
                val crop = state.cropRect
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val l = crop.left * size.width
                    val t = crop.top * size.height
                    val r = crop.right * size.width
                    val b = crop.bottom * size.height
                    drawRect(
                        color = Color(0xFF3B66F5),
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        style = Stroke(width = 5f)
                    )
                }
            }
            if (scale > 1.05f) {
                IconButton(
                    onClick = { scale = 1f; offsetX = 0f; offsetY = 0f },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Icon(Icons.Rounded.ZoomInMap, contentDescription = "Сбросить масштаб", tint = Color.White)
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        TextButton(onClick = { showCropControls = !showCropControls }) {
            Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(if (showCropControls) "Скрыть обрезку" else "Ручная обрезка")
        }
        TextButton(onClick = onPickAnother) {
            Text("Другое фото")
        }
    }

    if (showCropControls) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Границы по горизонтали", style = MaterialTheme.typography.labelMedium)
                RangeSlider(
                    value = state.cropRect.left..state.cropRect.right,
                    onValueChange = { range ->
                        if (range.endInclusive - range.start >= 0.2f) {
                            onUpdateCrop(state.cropRect.copy(left = range.start, right = range.endInclusive))
                        }
                    },
                    valueRange = 0f..1f
                )
                Text("Границы по вертикали", style = MaterialTheme.typography.labelMedium)
                RangeSlider(
                    value = state.cropRect.top..state.cropRect.bottom,
                    onValueChange = { range ->
                        if (range.endInclusive - range.start >= 0.2f) {
                            onUpdateCrop(state.cropRect.copy(top = range.start, bottom = range.endInclusive))
                        }
                    },
                    valueRange = 0f..1f
                )
            }
        }
    }

    Button(
        onClick = onRecognize,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
        Spacer(modifier = Modifier.size(8.dp))
        Text("Распознать расписание")
    }
}

@Composable
private fun ManualColumnSelectorCard(
    state: ImportUiState.NeedsColumnSelection,
    onSelectColumn: (Int) -> Unit,
    onCancel: () -> Unit
) {
    val bitmap = remember(state.localImagePath) {
        BitmapFactory.decodeFile(state.localImagePath)
    }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Выберите столбец группы «${state.targetGroup}»",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Автоматическая уверенность недостаточна. Нажмите на нужный столбец ниже или на заголовке таблицы:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (bitmap != null) {
                val ratio = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio.coerceIn(0.8f, 2.2f))
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        state.columns.forEach { col ->
                            val l = (col.leftPx.toFloat() / bitmap.width) * size.width
                            val r = (col.rightPx.toFloat() / bitmap.width) * size.width
                            drawRect(
                                color = Color(0x553B66F5),
                                topLeft = Offset(l, 0f),
                                size = Size(r - l, size.height),
                                style = Stroke(width = 3f)
                            )
                        }
                    }
                }
            }

            state.columns.forEach { col ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectColumn(col.columnIndex) },
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Столбец ${col.columnIndex + 1}: ${col.normalizedName}",
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = col.rawHeaderText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text("Отмена")
            }
        }
    }
}
