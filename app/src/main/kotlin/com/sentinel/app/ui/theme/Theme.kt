package com.sentinel.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sentinel.app.core.data.model.ThemeMode

private val FocusShieldDarkScheme = darkColorScheme(
    primary = DarkFocusPalette.indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF232245),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = DarkFocusPalette.violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2B2047),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = DarkFocusPalette.emerald,
    onTertiary = Color(0xFF022C22),
    error = DarkFocusPalette.rose,
    onError = Color.White,
    errorContainer = Color(0xFF3F121D),
    onErrorContainer = Color(0xFFFFE4E6),
    background = DarkFocusPalette.canvas,
    onBackground = DarkFocusPalette.textPrimary,
    surface = DarkFocusPalette.surfaceCard,
    onSurface = DarkFocusPalette.textPrimary,
    surfaceVariant = DarkFocusPalette.surfaceElevated,
    onSurfaceVariant = DarkFocusPalette.textSecondary,
    outline = DarkFocusPalette.hairlineBorder,
    outlineVariant = DarkFocusPalette.hairlineBorder,
)

private val FocusShieldLightScheme = lightColorScheme(
    primary = LightFocusPalette.indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = LightFocusPalette.violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = LightFocusPalette.emerald,
    onTertiary = Color.White,
    error = LightFocusPalette.rose,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF4C0519),
    background = LightFocusPalette.canvas,
    onBackground = LightFocusPalette.textPrimary,
    surface = LightFocusPalette.surfaceCard,
    onSurface = LightFocusPalette.textPrimary,
    surfaceVariant = LightFocusPalette.surfaceElevated,
    onSurfaceVariant = LightFocusPalette.textSecondary,
    outline = LightFocusPalette.hairlineBorder,
    outlineVariant = LightFocusPalette.hairlineBorder,
)

private val FocusShieldTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.15).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.5.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.5.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.15.sp,
    ),
)

val TabularNumStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun resolveIsDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun FocusShieldTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    val isDark = resolveIsDarkTheme(themeMode)
    FocusColors.applyPalette(isDark)
    MaterialTheme(
        colorScheme = if (isDark) FocusShieldDarkScheme else FocusShieldLightScheme,
        typography = FocusShieldTypography,
        content = content,
    )
}
