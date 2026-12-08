package com.para.schedule.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(
    tableName = "schedule_weeks",
    indices = [
        Index(value = ["groupName", "academicYear", "weekNumber"]),
        Index(value = ["startDate", "endDate"])
    ]
)
data class ScheduleWeekEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val academicYear: String,
    val weekNumber: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val groupName: String,
    val sourceImagePath: String?,
    val importedAt: Long,
    val detectedDateColRect: String? = null,
    val detectedTimeColRect: String? = null,
    val detectedGroupColRect: String? = null,
    val detectedHeaderRect: String? = null
)
