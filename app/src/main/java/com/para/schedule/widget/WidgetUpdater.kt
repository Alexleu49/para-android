package com.para.schedule.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.para.schedule.ParaApplication
import com.para.schedule.data.local.entity.WidgetConfigEntity
import com.para.schedule.data.preferences.AppThemeMode
import com.para.schedule.data.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object WidgetUpdater {

    private const val WORK_NAME = "para_widget_periodic_refresh"

    suspend fun updateAllWidgets(context: Context) = withContext(Dispatchers.IO) {
        val manager = AppWidgetManager.getInstance(context)

        val nextIds = manager.getAppWidgetIds(ComponentName(context, NextLessonWidgetProvider::class.java))
        if (nextIds.isNotEmpty()) {
            NextLessonWidgetProvider.updateWidgets(context, manager, nextIds)
        }

        val dayIds = manager.getAppWidgetIds(ComponentName(context, DayScheduleWidgetProvider::class.java))
        if (dayIds.isNotEmpty()) {
            DayScheduleWidgetProvider.updateWidgets(context, manager, dayIds)
        }

        val weekIds = manager.getAppWidgetIds(ComponentName(context, WeekScheduleWidgetProvider::class.java))
        if (weekIds.isNotEmpty()) {
            WeekScheduleWidgetProvider.updateWidgets(context, manager, weekIds)
        }
    }

    fun schedulePeriodicRefresh(context: Context) {
        val request = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun requestPinWidget(context: Context, providerClass: Class<*>): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, providerClass)
        return manager.requestPinAppWidget(provider, null, null)
    }

    fun resolveWidgetColors(
        context: Context,
        config: WidgetConfigEntity?,
        prefs: UserPreferences
    ): WidgetPalette {
        val themeName = config?.themeMode ?: prefs.widgetDefaultTheme.name
        val mode = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.SYSTEM)
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val isDark = when (mode) {
            AppThemeMode.SYSTEM -> systemDark
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK, AppThemeMode.AMOLED -> true
        }

        val alpha = (config?.backgroundAlpha ?: prefs.widgetDefaultAlpha).coerceIn(40, 255)
        val customHex = config?.backgroundColorHex ?: prefs.widgetDefaultBackgroundHex
        val baseBg = runCatching { Color.parseColor(customHex) }.getOrNull()
            ?: if (isDark) Color.parseColor("#1B202B") else Color.WHITE

        // If user left default white while choosing DARK theme, adapt cleanly to dark surface
        val resolvedBase = if (isDark && customHex.equals("#FFFFFF", ignoreCase = true)) {
            if (mode == AppThemeMode.AMOLED) Color.BLACK else Color.parseColor("#1B202B")
        } else {
            baseBg
        }

        val bgWithAlpha = Color.argb(
            alpha,
            Color.red(resolvedBase),
            Color.green(resolvedBase),
            Color.blue(resolvedBase)
        )
        val accent = runCatching { Color.parseColor(prefs.accentColorHex) }
            .getOrDefault(Color.parseColor("#3B66F5"))

        val isBgBright = (Color.red(resolvedBase) * 299 + Color.green(resolvedBase) * 587 + Color.blue(resolvedBase) * 114) / 1000 > 140
        return WidgetPalette(
            backgroundColor = bgWithAlpha,
            strokeColor = if (isBgBright) Color.argb(40, 20, 30, 50) else Color.argb(60, 255, 255, 255),
            primaryText = if (isBgBright) Color.parseColor("#141923") else Color.parseColor("#F1F4FA"),
            secondaryText = if (isBgBright) Color.parseColor("#5B6475") else Color.parseColor("#A5AEC0"),
            mutedText = if (isBgBright) Color.parseColor("#9BA3B4") else Color.parseColor("#6A7385"),
            accentColor = accent,
            ongoingBg = Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
        )
    }

    fun applyRoundedBackground(views: RemoteViews, imageViewId: Int, palette: WidgetPalette) {
        val w = 320
        val h = 180
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.backgroundColor }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.strokeColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val rect = RectF(1f, 1f, w - 1f, h - 1f)
        canvas.drawRoundRect(rect, 28f, 28f, bgPaint)
        canvas.drawRoundRect(rect, 28f, 28f, strokePaint)
        views.setImageViewBitmap(imageViewId, bmp)
    }
}

data class WidgetPalette(
    val backgroundColor: Int,
    val strokeColor: Int,
    val primaryText: Int,
    val secondaryText: Int,
    val mutedText: Int,
    val accentColor: Int,
    val ongoingBg: Int
)

class WidgetUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        WidgetUpdater.updateAllWidgets(applicationContext)
        return Result.success()
    }
}
