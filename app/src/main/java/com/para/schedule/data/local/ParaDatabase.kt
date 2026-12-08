package com.para.schedule.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.para.schedule.data.local.dao.AbbreviationDao
import com.para.schedule.data.local.dao.ScheduleDao
import com.para.schedule.data.local.dao.SubjectColorDao
import com.para.schedule.data.local.dao.WidgetConfigDao
import com.para.schedule.data.local.entity.AbbreviationEntity
import com.para.schedule.data.local.entity.LessonEntity
import com.para.schedule.data.local.entity.ScheduleWeekEntity
import com.para.schedule.data.local.entity.SubjectColorEntity
import com.para.schedule.data.local.entity.WidgetConfigEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        ScheduleWeekEntity::class,
        LessonEntity::class,
        AbbreviationEntity::class,
        SubjectColorEntity::class,
        WidgetConfigEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class ParaDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao
    abstract fun abbreviationDao(): AbbreviationDao
    abstract fun subjectColorDao(): SubjectColorDao
    abstract fun widgetConfigDao(): WidgetConfigDao

    companion object {
        fun build(context: Context): ParaDatabase {
            lateinit var db: ParaDatabase
            db = Room.databaseBuilder(
                context.applicationContext,
                ParaDatabase::class.java,
                "para_schedule.db"
            ).addCallback(object : Callback() {
                override fun onCreate(supportDb: SupportSQLiteDatabase) {
                    super.onCreate(supportDb)
                    CoroutineScope(Dispatchers.IO).launch {
                        // Seed suggested dictionary entries as UNCONFIRMED by default so
                        // original names remain untouched until user explicitly enables/confirms them.
                        db.abbreviationDao().insertAllIgnore(DEFAULT_SUGGESTED_ABBREVIATIONS)
                    }
                }
            }).build()
            return db
        }

        val DEFAULT_SUGGESTED_ABBREVIATIONS = listOf(
            AbbreviationEntity(shortForm = "Физ-ра", fullForm = "Физкультура", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Русс.литер.", fullForm = "Русская литература", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Русс.язык", fullForm = "Русский язык", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Кырг.язык", fullForm = "Кыргызский язык", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Кырг.литерат.", fullForm = "Кыргызская литература", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Англ.язык", fullForm = "Английский язык", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Техн.Соб.Java", fullForm = "Технология событийного программирования Java", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "Курсы КГ", fullForm = "Курсы компьютерной графики", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "П/О", fullForm = "Производственное обучение", isUserConfirmed = false),
            AbbreviationEntity(shortForm = "ЗОЖ", fullForm = "Здоровый образ жизни", isUserConfirmed = false)
        )
    }
}
