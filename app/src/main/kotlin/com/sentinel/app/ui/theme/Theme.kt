package com.sentinel.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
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
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp,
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
