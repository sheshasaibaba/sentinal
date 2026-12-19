package com.androidblocker.serious.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object FocusColors {
    val Canvas = Color(0xFF09090B)        // Zinc 950
    val SurfaceCard = Color(0xFF121216)   // Elevated dark card
    val SurfaceElevated = Color(0xFF18181D)
    val HairlineBorder = Color(0xFF27272A) // Zinc 800

    val TextPrimary = Color(0xFFFAFAFA)   // Zinc 50
    val TextSecondary = Color(0xFFA1A1AA) // Zinc 400
    val TextMuted = Color(0xFF71717A)     // Zinc 500

    val Indigo = Color(0xFF6366F1)        // Electric Indigo
    val Violet = Color(0xFF8B5CF6)        // Violet
    val Emerald = Color(0xFF10B981)       // Active / Granted
    val Amber = Color(0xFFF59E0B)         // Warning
    val Rose = Color(0xFFF43F5E)          // Blocked / Danger
    val Cyan = Color(0xFF06B6D4)          // Accent for mini-games

    val PrimaryGradient = Brush.horizontalGradient(
        colors = listOf(Indigo, Violet),
    )

    val SubtleIndigoGlow = Brush.horizontalGradient(
        colors = listOf(Indigo.copy(alpha = 0.22f), Violet.copy(alpha = 0.14f)),
    )
}
