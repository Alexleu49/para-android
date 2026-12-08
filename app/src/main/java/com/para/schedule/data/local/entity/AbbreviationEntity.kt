package com.para.schedule.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "abbreviations",
    indices = [Index(value = ["shortForm"], unique = true)]
)
data class AbbreviationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val shortForm: String,
    val fullForm: String,
    val isUserConfirmed: Boolean = false
)
