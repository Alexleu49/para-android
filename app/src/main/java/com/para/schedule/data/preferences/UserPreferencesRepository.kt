package com.para.schedule.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "para_user_prefs")

enum class AppThemeMode {
    SYSTEM, LIGHT, DARK, AMOLED
}

enum class ExportLayoutMode {
    VERTICAL, HORIZONTAL, SQUARE, COMPACT_TABLE
}

enum class ExportThemeMode {
    LIGHT, DARK, AMOLED, MATERIAL_YOU, TRANSPARENT
}

enum class ExportAspectRatio(val label: String, val widthRatio: Int, val heightRatio: Int) {
    RATIO_1_1("1:1", 1, 1),
    RATIO_4_3("4:3", 4, 3),
    RATIO_3_4("3:4", 3, 4),
    RATIO_9_16("9:16", 9, 16),
    RATIO_16_9("16:9", 16, 9)
}

data class UserPreferences(
    val selectedGroup: String = DEFAULT_GROUP,
    val hasCompletedOnboarding: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val useDynamicColors: Boolean = true,
    val accentColorHex: String = "#3B66F5",
    val showCompletedLessons: Boolean = true,
    val autoAdvanceNextDay: Boolean = true,
    val notificationsEnabled: Boolean = false,
    val notifyLeadMinutes: Set<Int> = setOf(10),
    val notifyBeforeFirstLesson: Boolean = false,
    val widgetDefaultTheme: AppThemeMode = AppThemeMode.SYSTEM,
    val widgetDefaultBackgroundHex: String = "#FFFFFF",
    val widgetDefaultAlpha: Int = 235,
    val exportLayoutMode: ExportLayoutMode = ExportLayoutMode.VERTICAL,
    val exportThemeMode: ExportThemeMode = ExportThemeMode.MATERIAL_YOU,
    val exportAspectRatio: ExportAspectRatio = ExportAspectRatio.RATIO_3_4,
    val exportTextScale: Float = 1.0f
) {
    companion object {
        const val DEFAULT_GROUP = "ВР-1-26"
        val KNOWN_GROUPS = listOf(
            "П-26", "СА-26", "ГД-1-26", "ГД-2-26", "ВР-1-26", "ВР-2-26",
            "СИТ-К-26", "П-25", "СА-25", "ГД-25", "ВР-1-25", "ВР-2-25"
        )
    }
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val SELECTED_GROUP = stringPreferencesKey("selected_group")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val ACCENT_COLOR_HEX = stringPreferencesKey("accent_color_hex")
        val SHOW_COMPLETED = booleanPreferencesKey("show_completed")
        val AUTO_ADVANCE_NEXT_DAY = booleanPreferencesKey("auto_advance_next_day")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val NOTIFY_LEAD_MINUTES = stringSetPreferencesKey("notify_lead_minutes")
        val NOTIFY_BEFORE_FIRST = booleanPreferencesKey("notify_before_first")
        val WIDGET_THEME = stringPreferencesKey("widget_theme")
        val WIDGET_BG_HEX = stringPreferencesKey("widget_bg_hex")
        val WIDGET_ALPHA = intPreferencesKey("widget_alpha")
        val EXPORT_LAYOUT = stringPreferencesKey("export_layout")
        val EXPORT_THEME = stringPreferencesKey("export_theme")
        val EXPORT_ASPECT = stringPreferencesKey("export_aspect")
        val EXPORT_TEXT_SCALE = floatPreferencesKey("export_text_scale")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            selectedGroup = prefs[Keys.SELECTED_GROUP] ?: UserPreferences.DEFAULT_GROUP,
            hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.SYSTEM,
            useDynamicColors = prefs[Keys.DYNAMIC_COLORS] ?: true,
            accentColorHex = prefs[Keys.ACCENT_COLOR_HEX] ?: "#3B66F5",
            showCompletedLessons = prefs[Keys.SHOW_COMPLETED] ?: true,
            autoAdvanceNextDay = prefs[Keys.AUTO_ADVANCE_NEXT_DAY] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: false,
            notifyLeadMinutes = prefs[Keys.NOTIFY_LEAD_MINUTES]
                ?.mapNotNull { it.toIntOrNull() }
                ?.toSet()
                ?: setOf(10),
            notifyBeforeFirstLesson = prefs[Keys.NOTIFY_BEFORE_FIRST] ?: false,
            widgetDefaultTheme = prefs[Keys.WIDGET_THEME]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.SYSTEM,
            widgetDefaultBackgroundHex = prefs[Keys.WIDGET_BG_HEX] ?: "#FFFFFF",
            widgetDefaultAlpha = prefs[Keys.WIDGET_ALPHA] ?: 235,
            exportLayoutMode = prefs[Keys.EXPORT_LAYOUT]?.let { runCatching { ExportLayoutMode.valueOf(it) }.getOrNull() }
                ?: ExportLayoutMode.VERTICAL,
            exportThemeMode = prefs[Keys.EXPORT_THEME]?.let { runCatching { ExportThemeMode.valueOf(it) }.getOrNull() }
                ?: ExportThemeMode.MATERIAL_YOU,
            exportAspectRatio = prefs[Keys.EXPORT_ASPECT]?.let { runCatching { ExportAspectRatio.valueOf(it) }.getOrNull() }
                ?: ExportAspectRatio.RATIO_3_4,
            exportTextScale = prefs[Keys.EXPORT_TEXT_SCALE] ?: 1.0f
        )
    }

    suspend fun getPreferencesOnce(): UserPreferences = preferencesFlow.first()

    suspend fun setSelectedGroup(group: String) {
        context.dataStore.edit {
            it[Keys.SELECTED_GROUP] = group.trim().ifEmpty { UserPreferences.DEFAULT_GROUP }
            it[Keys.ONBOARDING_DONE] = true
        }
    }

    suspend fun completeOnboarding(group: String) {
        setSelectedGroup(group)
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColors(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLORS] = enabled }
    }

    suspend fun setAccentColorHex(hex: String) {
        context.dataStore.edit { it[Keys.ACCENT_COLOR_HEX] = hex }
    }

    suspend fun setShowCompletedLessons(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_COMPLETED] = show }
    }

    suspend fun setAutoAdvanceNextDay(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_ADVANCE_NEXT_DAY] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun toggleNotifyLeadMinute(minute: Int) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.NOTIFY_LEAD_MINUTES]?.mapNotNull { it.toIntOrNull() }?.toMutableSet()
                ?: mutableSetOf(10)
            if (current.contains(minute)) {
                current.remove(minute)
            } else {
                current.add(minute)
            }
            prefs[Keys.NOTIFY_LEAD_MINUTES] = current.map { it.toString() }.toSet()
        }
    }

    suspend fun setNotifyBeforeFirstLesson(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFY_BEFORE_FIRST] = enabled }
    }

    suspend fun setWidgetAppearance(theme: AppThemeMode, backgroundHex: String, alpha: Int) {
        context.dataStore.edit {
            it[Keys.WIDGET_THEME] = theme.name
            it[Keys.WIDGET_BG_HEX] = backgroundHex
            it[Keys.WIDGET_ALPHA] = alpha.coerceIn(0, 255)
        }
    }

    suspend fun setExportDefaults(
        layout: ExportLayoutMode,
        theme: ExportThemeMode,
        aspectRatio: ExportAspectRatio,
        textScale: Float
    ) {
        context.dataStore.edit {
            it[Keys.EXPORT_LAYOUT] = layout.name
            it[Keys.EXPORT_THEME] = theme.name
            it[Keys.EXPORT_ASPECT] = aspectRatio.name
            it[Keys.EXPORT_TEXT_SCALE] = textScale.coerceIn(0.75f, 1.5f)
        }
    }

    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }
}
