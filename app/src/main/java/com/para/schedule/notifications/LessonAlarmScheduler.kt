package com.para.schedule.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.para.schedule.MainActivity
import com.para.schedule.ParaApplication
import com.para.schedule.R
import com.para.schedule.data.preferences.UserPreferences
import com.para.schedule.domain.logic.DateTimeParser
import com.para.schedule.domain.logic.ScheduleStatusCalculator
import com.para.schedule.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

object LessonNotificationChannel {
    const val CHANNEL_ID = "para_lesson_reminders"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Напоминания о парах",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Уведомления о начале занятий выбранной учебной группы"
        }
        manager.createNotificationChannel(channel)
    }
}

class LessonAlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canUseExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    suspend fun rescheduleAll(prefs: UserPreferences) {
        cancelScheduledWindow()
        if (!prefs.notificationsEnabled) return

        val app = context.applicationContext as? ParaApplication ?: return
        val weeks = app.container.scheduleRepository.getWeeksForGroupOnce(prefs.selectedGroup)
        val activeWeek = ScheduleStatusCalculator.resolveActiveWeek(weeks, LocalDate.now()) ?: return

        val now = LocalDateTime.now()
        val zone = ZoneId.systemDefault()
        val byDay = activeWeek.lessons.groupBy { it.date }

        var requestCode = 1000
        for ((date, dayLessons) in byDay) {
            val sorted = dayLessons.sortedBy { it.startTime }
            val firstLesson = sorted.firstOrNull()

            for (lesson in sorted) {
                for (leadMin in prefs.notifyLeadMinutes) {
                    val triggerDt = LocalDateTime.of(date, lesson.startTime).minusMinutes(leadMin.toLong())
                    if (triggerDt.isAfter(now)) {
                        val triggerMillis = triggerDt.atZone(zone).toInstant().toEpochMilli()
                        scheduleSingleAlarm(
                            requestCode = requestCode++,
                            triggerMillis = triggerMillis,
                            title = "Скоро пара: ${lesson.displaySubject}",
                            body = "Начало в ${DateTimeParser.formatTime(lesson.startTime)} (через $leadMin мин)" +
                                (lesson.room?.let { " • $it" } ?: "")
                        )
                    }
                }
            }

            if (prefs.notifyBeforeFirstLesson && firstLesson != null) {
                val morningDt = LocalDateTime.of(date, firstLesson.startTime).minusMinutes(45)
                if (morningDt.isAfter(now)) {
                    val triggerMillis = morningDt.atZone(zone).toInstant().toEpochMilli()
                    scheduleSingleAlarm(
                        requestCode = requestCode++,
                        triggerMillis = triggerMillis,
                        title = "Первая пара сегодня: ${firstLesson.displaySubject}",
                        body = "В ${DateTimeParser.formatTime(firstLesson.startTime)} • Группа ${activeWeek.groupName}"
                    )
                }
            }
        }
    }

    private fun scheduleSingleAlarm(
        requestCode: Int,
        triggerMillis: Long,
        title: String,
        body: String
    ) {
        val intent = Intent(context, LessonNotificationReceiver::class.java).apply {
            putExtra(LessonNotificationReceiver.EXTRA_TITLE, title)
            putExtra(LessonNotificationReceiver.EXTRA_BODY, body)
            putExtra(LessonNotificationReceiver.EXTRA_ID, requestCode)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (canUseExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        }
    }

    private fun cancelScheduledWindow() {
        for (code in 1000..1200) {
            val intent = Intent(context, LessonNotificationReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                code,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }
}

class LessonNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LessonNotificationChannel.ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Para — Расписание"
        val body = intent.getStringExtra(EXTRA_BODY) ?: "Скоро начало занятия"
        val notifId = intent.getIntExtra(EXTRA_ID, 2001)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, LessonNotificationChannel.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_para)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_ID = "extra_id"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? ParaApplication
                if (app != null) {
                    val prefs = app.container.preferencesRepository.getPreferencesOnce()
                    app.container.alarmScheduler.rescheduleAll(prefs)
                    WidgetUpdater.updateAllWidgets(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
