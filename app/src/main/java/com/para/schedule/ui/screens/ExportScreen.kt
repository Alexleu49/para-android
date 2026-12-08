package com.para.schedule.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.para.schedule.data.preferences.ExportAspectRatio
import com.para.schedule.data.preferences.ExportLayoutMode
import com.para.schedule.data.preferences.ExportThemeMode
import com.para.schedule.data.preferences.UserPreferences
import com.para.schedule.domain.model.ScheduleWeekModel
import com.para.schedule.export.ExportOptions
import com.para.schedule.export.ExportSourceMode
import com.para.schedule.export.ScheduleImageExporter
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
    week: ScheduleWeekModel,
    prefs: UserPreferences,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val hasOriginalCropAvailable = remember(week) {
        !week.sourceImagePath.isNullOrBlank() &&
            File(week.sourceImagePath).exists() &&
            !week.detectedDateColRect.isNullOrBlank() &&
            !week.detectedTimeColRect.isNullOrBlank() &&
            !week.detectedGroupColRect.isNullOrBlank()
    }

    var sourceMode by remember { mutableStateOf(ExportSourceMode.MODERN_RENDER) }
    var layoutMode by remember { mutableStateOf(prefs.exportLayoutMode) }
    var themeMode by remember { mutableStateOf(prefs.exportThemeMode) }
    var aspectRatio by remember { mutableStateOf(prefs.exportAspectRatio) }
    var textScale by remember { mutableFloatStateOf(prefs.exportTextScale) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(false) }

    LaunchedEffect(week, sourceMode, layoutMode, themeMode, aspectRatio, textScale) {
        isRendering = true
        val options = ExportOptions(
            sourceMode = sourceMode,
            layoutMode = layoutMode,
            themeMode = themeMode,
            aspectRatio = aspectRatio,
            textScale = textScale,
            accentColorHex = prefs.accentColorHex
        )
        previewBitmap = ScheduleImageExporter.generateBitmap(week, options)
        isRendering = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Экспорт в PNG • ${week.groupName}") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Mode A vs Mode B
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = sourceMode == ExportSourceMode.MODERN_RENDER,
                    onClick = { sourceMode = ExportSourceMode.MODERN_RENDER },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) {
                    Text("Современный вид")
                }
                SegmentedButton(
                    selected = sourceMode == ExportSourceMode.ORIGINAL_TABLE_CROP,
                    onClick = { sourceMode = ExportSourceMode.ORIGINAL_TABLE_CROP },
                    enabled = hasOriginalCropAvailable,
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) {
                    Text("Оригинал таблицы")
                }
            }

            // Live preview box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (themeMode == ExportThemeMode.TRANSPARENT) Color(0xFFCCCCCC)
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Предпросмотр PNG",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    )
                }
                if (isRendering) {
                    CircularProgressIndicator()
                }
            }

            if (sourceMode == ExportSourceMode.MODERN_RENDER) {
                Text("Компоновка", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ExportLayoutMode.VERTICAL to "Вертикальная",
                        ExportLayoutMode.HORIZONTAL to "Горизонтальная",
                        ExportLayoutMode.SQUARE to "Квадрат",
                        ExportLayoutMode.COMPACT_TABLE to "Компактная таблица"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = layoutMode == mode,
                            onClick = { layoutMode = mode },
                            label = { Text(label) }
                        )
                    }
                }

                Text("Соотношение сторон", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = aspectRatio == ratio,
                            onClick = { aspectRatio = ratio },
                            label = { Text(ratio.label) }
                        )
                    }
                }
            }

            Text("Оформление", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ExportThemeMode.MATERIAL_YOU to "Material You",
                    ExportThemeMode.LIGHT to "Светлая",
                    ExportThemeMode.DARK to "Тёмная",
                    ExportThemeMode.AMOLED to "AMOLED",
                    ExportThemeMode.TRANSPARENT to "Прозрачный PNG"
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { themeMode = mode },
                        label = { Text(label) }
                    )
                }
            }

            Text("Размер текста: ${(textScale * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = textScale,
                onValueChange = { textScale = it },
                valueRange = 0.8f..1.35f
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val bmp = previewBitmap ?: return@OutlinedButton
                        scope.launch {
                            val fileName = ScheduleImageExporter.buildExportFileName(week)
                            val shareIntent = ScheduleImageExporter.createShareIntent(context, bmp, fileName)
                            context.startActivity(android.content.Intent.createChooser(shareIntent, "Поделиться расписанием"))
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Поделиться")
                }

                Button(
                    onClick = {
                        val bmp = previewBitmap ?: return@Button
                        scope.launch {
                            val fileName = ScheduleImageExporter.buildExportFileName(week)
                            val uri = ScheduleImageExporter.saveToGallery(context, bmp, fileName)
                            val msg = if (uri != null) {
                                "Сохранено в Pictures/Para/$fileName"
                            } else {
                                "Не удалось сохранить файл"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1.2f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("В галерею")
                }
            }
        }
    }
}
