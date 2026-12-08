package com.para.schedule

import android.app.Application
import com.para.schedule.di.AppContainer
import com.para.schedule.notifications.LessonNotificationChannel
import com.para.schedule.widget.WidgetUpdater

class ParaApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        LessonNotificationChannel.ensureChannel(this)
        WidgetUpdater.schedulePeriodicRefresh(this)
    }
}
