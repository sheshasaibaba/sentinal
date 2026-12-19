package com.androidblocker.serious.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val FocusShieldDarkScheme = darkColorScheme(
    primary = FocusColors.Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF232245),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = FocusColors.Violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2B2047),
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = FocusColors.Emerald,
    onTertiary = Color(0xFF022C22),
    error = FocusColors.Rose,
    onError = Color.White,
    errorContainer = Color(0xFF3F121D),
    onErrorContainer = Color(0xFFFFE4E6),
    background = FocusColors.Canvas,
    onBackground = FocusColors.TextPrimary,
    surface = FocusColors.SurfaceCard,
    onSurface = FocusColors.TextPrimary,
    surfaceVariant = FocusColors.SurfaceElevated,
    onSurfaceVariant = FocusColors.TextSecondary,
    outline = FocusColors.HairlineBorder,
    outlineVariant = FocusColors.HairlineBorder,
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
fun FocusShieldTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = FocusShieldDarkScheme,
        typography = FocusShieldTypography,
        content = content,
    )
}
