package com.para.schedule.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.para.schedule.data.local.entity.SubjectColorEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SubjectColorDao {
    @Query("SELECT * FROM subject_colors ORDER BY subjectNormalized ASC")
    fun observeAll(): Flow<List<SubjectColorEntity>>

    @Query("SELECT * FROM subject_colors")
    suspend fun getAllOnce(): List<SubjectColorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SubjectColorEntity)

    @Query("DELETE FROM subject_colors WHERE subjectNormalized = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM subject_colors")
    suspend fun deleteAll()
}
