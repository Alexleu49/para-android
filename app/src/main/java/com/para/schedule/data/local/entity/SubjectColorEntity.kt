package com.para.schedule.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "subject_colors")
data class SubjectColorEntity(
    @PrimaryKey
    val subjectNormalized: String,
    val colorHex: String
)
