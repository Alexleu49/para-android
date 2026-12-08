package com.para.schedule.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.para.schedule.data.preferences.AppThemeMode

private val ParaTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
)

private fun buildLightColors(accent: Color): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    primaryContainer = accent.copy(alpha = 0.14f),
    onPrimaryContainer = Color(0xFF10204A),
    secondary = Color(0xFF566075),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E8F4),
    onSecondaryContainer = Color(0xFF1A2233),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF141824),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141824),
    surfaceVariant = Color(0xFFECEFF6),
    onSurfaceVariant = Color(0xFF565F73),
    outline = Color(0xFFD2D8E6)
)

private fun buildDarkColors(accent: Color, amoled: Boolean): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = Color(0xFF0A1228),
    primaryContainer = accent.copy(alpha = 0.24f),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFF9BA5BA),
    onSecondary = Color(0xFF181E2B),
    secondaryContainer = Color(0xFF262D3C),
    onSecondaryContainer = Color(0xFFDCE2F0),
    background = if (amoled) Color.Black else Color(0xFF11141B),
    onBackground = Color(0xFFEEF1F8),
    surface = if (amoled) Color(0xFF080A0F) else Color(0xFF181C25),
    onSurface = Color(0xFFEEF1F8),
    surfaceVariant = if (amoled) Color(0xFF12151E) else Color(0xFF232936),
    onSurfaceVariant = Color(0xFFA0A9BC),
    outline = if (amoled) Color(0xFF262B36) else Color(0xFF32394A)
)

@Composable
fun ParaTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    useDynamicColors: Boolean = true,
    accentHex: String = "#3B66F5",
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
    }
    val isAmoled = themeMode == AppThemeMode.AMOLED

    val accent = runCatching { Color(android.graphics.Color.parseColor(accentHex)) }
        .getOrDefault(Color(0xFF3B66F5))

    val context = LocalContext.current
    val baseScheme = if (useDynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (isDark) buildDarkColors(accent, isAmoled) else buildLightColors(accent)
    }

    val colorScheme = if (isAmoled) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color(0xFF080A0F),
            surfaceContainer = Color(0xFF0E1118),
            surfaceContainerLow = Color(0xFF080A0F),
            surfaceContainerHigh = Color(0xFF161A24)
        )
    } else {
        baseScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !isDark
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ParaTypography,
        content = content
    )
}
