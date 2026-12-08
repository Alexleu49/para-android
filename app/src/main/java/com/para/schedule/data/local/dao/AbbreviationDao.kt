package com.para.schedule.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.para.schedule.data.local.entity.AbbreviationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AbbreviationDao {
    @Query("SELECT * FROM abbreviations ORDER BY shortForm ASC")
    fun observeAll(): Flow<List<AbbreviationEntity>>

    @Query("SELECT * FROM abbreviations")
    suspend fun getAllOnce(): List<AbbreviationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AbbreviationEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<AbbreviationEntity>)

    @Update
    suspend fun update(item: AbbreviationEntity)

    @Query("DELETE FROM abbreviations WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM abbreviations")
    suspend fun deleteAll()
}
