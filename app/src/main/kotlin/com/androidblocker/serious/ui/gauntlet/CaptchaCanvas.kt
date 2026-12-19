package com.androidblocker.serious.ui.gauntlet

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import kotlin.random.Random

object CaptchaGenerator {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generateCode(length: Int = 6, random: Random = Random.Default): String {
        return buildString(length) {
            repeat(length) {
                append(ALPHABET[random.nextInt(ALPHABET.length)])
            }
        }
    }
}

@Composable
fun CaptchaCanvas(
    code: String,
    seed: Int,
    modifier: Modifier = Modifier,
) {
    val palette = remember {
        listOf(
            FocusColors.Indigo,
            FocusColors.Violet,
            FocusColors.Emerald,
            FocusColors.Amber,
            FocusColors.Rose,
            FocusColors.Cyan,
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FocusColors.SurfaceElevated)
            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(14.dp)),
    ) {
        val rng = Random(seed)

        // Background interference lines
        repeat(10) {
            val color = palette[rng.nextInt(palette.size)].copy(alpha = 0.35f)
            drawLine(
                color = color,
                start = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                end = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
                strokeWidth = rng.nextFloat() * 3.5f + 1.5f,
                cap = StrokeCap.Round,
            )
        }

        // Speckle dots
        repeat(36) {
            drawCircle(
                color = palette[rng.nextInt(palette.size)].copy(alpha = 0.25f),
                radius = rng.nextFloat() * 3f + 1.5f,
                center = Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height),
            )
        }

        // Rotated alphanumeric glyphs
        val nativeCanvas = drawContext.canvas.nativeCanvas
        // One Paint per frame instead of one per glyph.
        val glyphPaint = Paint().apply {
            isAntiAlias = true
            textSize = size.height * 0.50f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val slotWidth = size.width / (code.length + 1)
        val baseY = size.height * 0.64f

        code.forEachIndexed { idx, ch ->
            glyphPaint.color = palette[rng.nextInt(palette.size)].toArgb()
            val x = slotWidth * (idx + 1) + (rng.nextFloat() - 0.5f) * 14f
            val y = baseY + (rng.nextFloat() - 0.5f) * 18f
            val angle = (rng.nextFloat() - 0.5f) * 38f

            nativeCanvas.save()
            nativeCanvas.rotate(angle, x, y)
            nativeCanvas.drawText(ch.toString(), x, y, glyphPaint)
            nativeCanvas.restore()
        }

        // Foreground strike-through noise lines
        repeat(3) {
            drawLine(
                color = Color.White.copy(alpha = 0.22f),
                start = Offset(0f, rng.nextFloat() * size.height),
                end = Offset(size.width, rng.nextFloat() * size.height),
                strokeWidth = 2.5f,
                cap = StrokeCap.Round,
            )
        }
    }
}
