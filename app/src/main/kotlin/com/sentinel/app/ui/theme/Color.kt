package com.sentinel.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class FocusPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val hairlineBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val indigo: Color,
    val violet: Color,
    val emerald: Color,
    val amber: Color,
    val rose: Color,
    val cyan: Color,
)

val DarkFocusPalette = FocusPalette(
    isDark = true,
    canvas = Color(0xFF09090B),
    surfaceCard = Color(0xFF121216),
    surfaceElevated = Color(0xFF18181D),
    hairlineBorder = Color(0xFF27272A),
    textPrimary = Color(0xFFFAFAFA),
    textSecondary = Color(0xFFA1A1AA),
    textMuted = Color(0xFF71717A),
    indigo = Color(0xFF6366F1),
    violet = Color(0xFF8B5CF6),
    emerald = Color(0xFF10B981),
    amber = Color(0xFFF59E0B),
    rose = Color(0xFFF43F5E),
    cyan = Color(0xFF06B6D4),
)

val LightFocusPalette = FocusPalette(
    isDark = false,
    canvas = Color(0xFFF8F9FA),
    surfaceCard = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF1F3F5),
    hairlineBorder = Color(0xFFE4E4E7),
    textPrimary = Color(0xFF09090B),
    textSecondary = Color(0xFF52525B),
    textMuted = Color(0xFF71717A),
    indigo = Color(0xFF4F46E5),
    violet = Color(0xFF7C3AED),
    emerald = Color(0xFF059669),
    amber = Color(0xFFD97706),
    rose = Color(0xFFE11D48),
    cyan = Color(0xFF0891B2),
)

@Stable
object FocusColors {
    private var palette by mutableStateOf(DarkFocusPalette)

    fun applyPalette(isDark: Boolean) {
        val next = if (isDark) DarkFocusPalette else LightFocusPalette
        if (palette != next) {
            palette = next
        }
    }

    val isDark: Boolean get() = palette.isDark
    val Canvas: Color get() = palette.canvas
    val SurfaceCard: Color get() = palette.surfaceCard
    val SurfaceElevated: Color get() = palette.surfaceElevated
    val HairlineBorder: Color get() = palette.hairlineBorder

    val TextPrimary: Color get() = palette.textPrimary
    val TextSecondary: Color get() = palette.textSecondary
    val TextMuted: Color get() = palette.textMuted

    val Indigo: Color get() = palette.indigo
    val Violet: Color get() = palette.violet
    val Emerald: Color get() = palette.emerald
    val Amber: Color get() = palette.amber
    val Rose: Color get() = palette.rose
    val Cyan: Color get() = palette.cyan

    val PrimaryGradient: Brush
        get() = Brush.horizontalGradient(colors = listOf(Indigo, Violet))

    val SubtleIndigoGlow: Brush
        get() = Brush.horizontalGradient(
            colors = listOf(Indigo.copy(alpha = 0.22f), Violet.copy(alpha = 0.14f)),
        )
}
