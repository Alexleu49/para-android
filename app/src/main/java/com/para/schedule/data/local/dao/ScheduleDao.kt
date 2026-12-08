package com.para.schedule.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.para.schedule.data.local.entity.LessonEntity
import com.para.schedule.data.local.entity.ScheduleWeekEntity
import kotlinx.coroutines.flow.Flow

data class ScheduleWeekWithLessons(
    @Embedded val week: ScheduleWeekEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "scheduleWeekId"
    )
    val lessons: List<LessonEntity>
)

@Dao
interface ScheduleDao {
    @Transaction
    @Query("SELECT * FROM schedule_weeks WHERE groupName = :groupName ORDER BY startDate DESC")
    fun observeWeeksForGroup(groupName: String): Flow<List<ScheduleWeekWithLessons>>

    @Transaction
    @Query("SELECT * FROM schedule_weeks ORDER BY startDate DESC, importedAt DESC")
    fun observeAllWeeks(): Flow<List<ScheduleWeekWithLessons>>

    @Transaction
    @Query("SELECT * FROM schedule_weeks WHERE id = :weekId")
    fun observeWeekById(weekId: Long): Flow<ScheduleWeekWithLessons?>

    @Transaction
    @Query("SELECT * FROM schedule_weeks WHERE groupName = :groupName ORDER BY startDate DESC")
    suspend fun getWeeksForGroupOnce(groupName: String): List<ScheduleWeekWithLessons>

    @Transaction
    @Query("SELECT * FROM schedule_weeks WHERE id = :weekId")
    suspend fun getWeekByIdOnce(weekId: Long): ScheduleWeekWithLessons?

    @Transaction
    @Query(
        """
        SELECT * FROM schedule_weeks
        WHERE groupName = :groupName AND weekNumber = :weekNumber AND academicYear = :academicYear
        LIMIT 1
        """
    )
    suspend fun findMatchingWeek(
        groupName: String,
        weekNumber: Int,
        academicYear: String
    ): ScheduleWeekWithLessons?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeek(week: ScheduleWeekEntity): Long

    @Update
    suspend fun updateWeek(week: ScheduleWeekEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLessons(lessons: List<LessonEntity>)

    @Query("DELETE FROM lessons WHERE scheduleWeekId = :weekId")
    suspend fun deleteLessonsForWeek(weekId: Long)

    @Query("DELETE FROM schedule_weeks WHERE id = :weekId")
    suspend fun deleteWeekById(weekId: Long)

    @Query("DELETE FROM schedule_weeks")
    suspend fun deleteAllWeeks()

    @Query("UPDATE schedule_weeks SET sourceImagePath = NULL WHERE id = :weekId")
    suspend fun clearSourceImagePath(weekId: Long)

    @Query("UPDATE schedule_weeks SET sourceImagePath = NULL")
    suspend fun clearAllSourceImagePaths()

    @Transaction
    suspend fun saveWeekWithLessons(
        week: ScheduleWeekEntity,
        lessons: List<LessonEntity>,
        replaceExistingWeekId: Long? = null
    ): Long {
        if (replaceExistingWeekId != null) {
            deleteLessonsForWeek(replaceExistingWeekId)
            val updated = week.copy(id = replaceExistingWeekId)
            updateWeek(updated)
            insertLessons(lessons.map { it.copy(id = 0L, scheduleWeekId = replaceExistingWeekId) })
            return replaceExistingWeekId
        } else {
            val newId = insertWeek(week.copy(id = 0L))
            insertLessons(lessons.map { it.copy(id = 0L, scheduleWeekId = newId) })
            return newId
        }
    }
}
