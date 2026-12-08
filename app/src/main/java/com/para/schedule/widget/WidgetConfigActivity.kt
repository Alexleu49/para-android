package com.para.schedule.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import com.para.schedule.ParaApplication
import com.para.schedule.data.local.entity.WidgetConfigEntity
import com.para.schedule.ui.theme.ParaTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val app = application as ParaApplication
        val manager = AppWidgetManager.getInstance(this)
        val providerInfo = manager.getAppWidgetInfo(appWidgetId)
        val widgetType = when (providerInfo?.provider?.className) {
            DayScheduleWidgetProvider::class.java.name -> DayScheduleWidgetProvider.WIDGET_TYPE
            WeekScheduleWidgetProvider::class.java.name -> WeekScheduleWidgetProvider.WIDGET_TYPE
            else -> NextLessonWidgetProvider.WIDGET_TYPE
        }

        val bgOptions = listOf("#FFFFFF", "#EEF2FA", "#1B202B", "#000000", "#1E3A5F")

        setContent {
            ParaTheme {
                val scope = rememberCoroutineScope()
                var themeMode by remember { mutableStateOf("SYSTEM") }
                var bgHex by remember { mutableStateOf("#FFFFFF") }
                var alphaSlider by remember { mutableFloatStateOf(235f) }
                var showCompleted by remember { mutableStateOf(true) }
                var autoAdvance by remember { mutableStateOf(true) }

                Scaffold(
                    topBar = {
                        TopAppBar(title = { Text("Настройка виджета Para") })
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("Тема оформления", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("SYSTEM" to "Система", "LIGHT" to "Светлая", "DARK" to "Тёмная").forEach { (key, label) ->
                                FilterChip(
                                    selected = themeMode == key,
                                    onClick = { themeMode = key },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Text("Цвет фона", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            bgOptions.forEach { hex ->
                                val parsed = Color(android.graphics.Color.parseColor(hex))
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(parsed)
                                        .border(
                                            width = if (bgHex == hex) 3.dp else 1.dp,
                                            color = if (bgHex == hex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable { bgHex = hex }
                                )
                            }
                        }

                        Text(
                            "Непрозрачность фона: ${(alphaSlider / 255f * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Slider(
                            value = alphaSlider,
                            onValueChange = { alphaSlider = it },
                            valueRange = 80f..255f
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Показывать завершённые пары")
                            Switch(checked = showCompleted, onCheckedChange = { showCompleted = it })
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Переход на следующий день после пар")
                            Switch(checked = autoAdvance, onCheckedChange = { autoAdvance = it })
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Button(
                            onClick = {
                                scope.launch {
                                    app.container.scheduleRepository.saveWidgetConfig(
                                        WidgetConfigEntity(
                                            appWidgetId = appWidgetId,
                                            widgetType = widgetType,
                                            themeMode = themeMode,
                                            backgroundColorHex = bgHex,
                                            backgroundAlpha = alphaSlider.roundToInt(),
                                            showCompleted = showCompleted,
                                            autoAdvanceNextDay = autoAdvance
                                        )
                                    )
                                    WidgetUpdater.updateAllWidgets(this@WidgetConfigActivity)
                                    val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                    setResult(RESULT_OK, result)
                                    finish()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("Сохранить виджет")
                        }
                    }
                }
            }
        }
    }
}
