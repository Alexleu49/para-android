package com.para.schedule.di

import android.content.Context
import com.para.schedule.data.local.ParaDatabase
import com.para.schedule.data.preferences.UserPreferencesRepository
import com.para.schedule.data.repository.ScheduleRepository
import com.para.schedule.notifications.LessonAlarmScheduler
import com.para.schedule.ocr.ScheduleOcrPipeline
import com.para.schedule.ocr.TessDataManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: ParaDatabase by lazy { ParaDatabase.build(appContext) }
    val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(appContext) }
    val scheduleRepository: ScheduleRepository by lazy { ScheduleRepository(appContext, database) }
    val tessDataManager: TessDataManager by lazy { TessDataManager(appContext) }
    val ocrPipeline: ScheduleOcrPipeline by lazy { ScheduleOcrPipeline(appContext, tessDataManager) }
    val alarmScheduler: LessonAlarmScheduler by lazy { LessonAlarmScheduler(appContext) }
}
