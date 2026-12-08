package com.para.schedule.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "widget_configs")
data class WidgetConfigEntity(
    @PrimaryKey
    val appWidgetId: Int,
    val widgetType: String, // NEXT_LESSON, DAY_SCHEDULE, WEEK_SCHEDULE
    val themeMode: String = "SYSTEM", // SYSTEM, LIGHT, DARK
    val backgroundColorHex: String? = null,
    val backgroundAlpha: Int = 235,
    val showCompleted: Boolean = true,
    val autoAdvanceNextDay: Boolean = true
)
