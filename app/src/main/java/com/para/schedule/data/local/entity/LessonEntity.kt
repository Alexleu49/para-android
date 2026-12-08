package com.para.schedule.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.LocalTime

@Entity(
    tableName = "lessons",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleWeekEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleWeekId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["scheduleWeekId"]),
        Index(value = ["date", "startTime"])
    ]
)
data class LessonEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val scheduleWeekId: Long,
    val date: LocalDate,
    val pairNumber: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val originalSubject: String,
    val displaySubject: String,
    val room: String? = null,
    val extraInfo: String? = null,
    val cellColorHex: String? = null,
    val confidence: Float? = null,
    val sourceCropRect: String? = null
)
