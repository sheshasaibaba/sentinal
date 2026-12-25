package com.sentinel.app.ui.gauntlet

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Resolution-independent procedural surface materials rendered inside [drawWithCache] so grain,
 * bevels, and geometry are computed once per size change rather than per frame.
 */
enum class SurfaceMaterial {
    BRUSHED_METAL,
    CARBON_WEAVE,
    SLATE_STONE,
    MATTE_RUBBER,
    WALNUT_WOOD,
}

fun Modifier.materialSurface(
    shape: Shape,
    base: Color,
    material: SurfaceMaterial = SurfaceMaterial.BRUSHED_METAL,
    seed: Int = 7,
    glow: Color? = null,
    glowAlpha: Float = 0f,
    bevelIntensity: Float = 1f,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
    }
    val rnd = Random(seed)

    val bodyBrush = Brush.verticalGradient(
        colors = listOf(
            lerp(base, Color.White, 0.16f),
            base,
            lerp(base, Color.Black, 0.34f),
        ),
    )

    // Pre-computed horizontal micro-scratches for brushed metal or wavy fibers for walnut wood
    val metalLines = if (material == SurfaceMaterial.BRUSHED_METAL || material == SurfaceMaterial.WALNUT_WOOD) {
        val count = (h / 2.2f).toInt().coerceIn(14, 150)
        List(count) {
            Triple(
                rnd.nextFloat() * h,
                0.022f + rnd.nextFloat() * 0.065f,
                rnd.nextBoolean(),
            )
        }
    } else {
        emptyList()
    }

    // Pre-computed mineral / rubber micro-stipple
    val stipplePoints = when (material) {
        SurfaceMaterial.SLATE_STONE -> List(110) {
            Triple(
                Offset(rnd.nextFloat() * w, rnd.nextFloat() * h),
                0.7f + rnd.nextFloat() * 1.9f,
                rnd.nextBoolean(),
            )
        }
        SurfaceMaterial.MATTE_RUBBER -> List(85) {
            Triple(
                Offset(rnd.nextFloat() * w, rnd.nextFloat() * h),
                0.6f + rnd.nextFloat() * 1.1f,
                rnd.nextBoolean(),
            )
        }
        else -> emptyList()
    }

    // Diagonal satin highlight simulating overhead studio lighting
    val satinSheen = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.16f * bevelIntensity),
            Color.White.copy(alpha = 0.02f * bevelIntensity),
            Color.Transparent,
            Color.White.copy(alpha = 0.06f * bevelIntensity),
        ),
        start = Offset.Zero,
        end = Offset(w, h),
    )

    // Top-left catchlight fading into bottom-right shadow bevel
    val bevelBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.42f * bevelIntensity),
            Color.White.copy(alpha = 0.08f * bevelIntensity),
            Color.Black.copy(alpha = 0.58f * bevelIntensity),
        ),
        start = Offset.Zero,
        end = Offset(w, h),
    )

    // Subtle brushed highlight band across upper third
    val metalBand = Brush.horizontalGradient(
        colors = listOf(
            Color.Transparent,
            Color.White.copy(alpha = 0.09f),
            Color.Transparent,
        ),
    )

    val bevelWidth = (minOf(w, h) * 0.024f).coerceIn(1.5f, 3.5f)
    val weaveCell = (minOf(w, h) / 13f).coerceIn(4.5f, 9f)
    val carbonWeaveBrush: ShaderBrush? = if (material == SurfaceMaterial.CARBON_WEAVE) {
        val cellPx = weaveCell.roundToInt().coerceAtLeast(4)
        val tileSize = cellPx * 4
        val bmp = android.graphics.Bitmap.createBitmap(
            tileSize,
            tileSize,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        val c = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint()
        val colors = intArrayOf(
            Color.Black.copy(alpha = 0.30f).toArgb(),
            Color.White.copy(alpha = 0.055f).toArgb(),
            Color.Black.copy(alpha = 0.14f).toArgb(),
            Color.White.copy(alpha = 0.025f).toArgb(),
        )
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                paint.color = colors[(row + col) % 4]
                val left = (col * cellPx).toFloat()
                val top = (row * cellPx).toFloat()
                c.drawRect(left, top, left + cellPx, top + cellPx, paint)
            }
        }
        ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    } else {
        null
    }

    onDrawBehind {
        clipPath(path) {
            drawRect(brush = bodyBrush)

            when (material) {
                SurfaceMaterial.BRUSHED_METAL -> {
                    for ((y, alpha, isLight) in metalLines) {
                        drawLine(
                            color = if (isLight) Color.White.copy(alpha = alpha) else Color.Black.copy(alpha = alpha * 1.35f),
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1.1f,
                        )
                    }
                    drawRect(brush = metalBand)
                }

                SurfaceMaterial.CARBON_WEAVE -> {
                    if (carbonWeaveBrush != null) {
                        drawRect(brush = carbonWeaveBrush)
                    }
                }

                SurfaceMaterial.SLATE_STONE -> {
                    for ((pt, r, isLight) in stipplePoints) {
                        drawCircle(
                            color = if (isLight) Color.White.copy(alpha = 0.065f) else Color.Black.copy(alpha = 0.20f),
                            radius = r,
                            center = pt,
                        )
                    }
                }

                SurfaceMaterial.MATTE_RUBBER -> {
                    for ((pt, r, isLight) in stipplePoints) {
                        drawCircle(
                            color = if (isLight) Color.White.copy(alpha = 0.045f) else Color.Black.copy(alpha = 0.18f),
                            radius = r,
                            center = pt,
                        )
                    }
                    // Soft subtle concave pad dish shadow
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.18f), Color.Transparent),
                            center = center,
                            radius = minOf(w, h) * 0.55f,
                        ),
                    )
                }

                SurfaceMaterial.WALNUT_WOOD -> {
                    // Rich organic wood fibers + subtle warm dark grain bands
                    for ((idx, line) in metalLines.withIndex()) {
                        val (y, alpha, isLight) = line
                        val wave = kotlin.math.sin((idx * 0.35f) + seed) * 3.5f
                        drawLine(
                            color = if (isLight) Color(0xFFD6A87C).copy(alpha = alpha * 1.15f) else Color(0xFF1A0F08).copy(alpha = alpha * 2.1f),
                            start = Offset(0f, y),
                            end = Offset(w, (y + wave).coerceIn(0f, h)),
                            strokeWidth = if (idx % 5 == 0) 2.2f else 1.2f,
                        )
                    }
                    // Warm satin wood polish sheen
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFFFE4C4).copy(alpha = 0.09f),
                                Color.Transparent,
                                Color(0xFF120905).copy(alpha = 0.24f),
                            ),
                            start = Offset.Zero,
                            end = Offset(w, h),
                        ),
                    )
                }
            }

            drawRect(brush = satinSheen)

            if (glow != null && glowAlpha > 0.01f) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glow.copy(alpha = 0.78f * glowAlpha),
                            glow.copy(alpha = 0.24f * glowAlpha),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = minOf(w, h) * 0.85f,
                    ),
                )
            }
        }

        drawPath(path = path, brush = bevelBrush, style = Stroke(width = bevelWidth))
    }
}

/**
 * Machined recessed hardware tray/deck with inner top-left shadow, bottom-right catchlight,
 * subtle carbon housing grain, and optional corner hex-screw accents.
 */
fun Modifier.recessedHardwareTray(
    cornerRadius: Dp = 16.dp,
    showScrews: Boolean = true,
    accentBorder: Color = Color(0xFF27272A),
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val radiusPx = cornerRadius.toPx()
    val corner = CornerRadius(radiusPx, radiusPx)
    val baseFill = Brush.verticalGradient(
        colors = listOf(Color(0xFF060608), Color(0xFF0D0D11), Color(0xFF121217)),
    )
    val innerTopShadow = Brush.verticalGradient(
        colors = listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
        startY = 0f,
        endY = 22f,
    )
    val innerLeftShadow = Brush.horizontalGradient(
        colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
        startX = 0f,
        endX = 18f,
    )
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.Black.copy(alpha = 0.85f),
            accentBorder,
            Color.White.copy(alpha = 0.16f),
        ),
        start = Offset.Zero,
        end = Offset(w, h),
    )
    val inset = (radiusPx * 0.65f).coerceIn(10f, 16f)
    val screwPositions = listOf(
        Offset(inset, inset),
        Offset(w - inset, inset),
        Offset(inset, h - inset),
        Offset(w - inset, h - inset),
    )

    onDrawBehind {
        drawRoundRect(brush = baseFill, cornerRadius = corner)
        drawRoundRect(brush = innerTopShadow, cornerRadius = corner)
        drawRoundRect(brush = innerLeftShadow, cornerRadius = corner)
        drawRoundRect(
            brush = rimBrush,
            cornerRadius = corner,
            style = Stroke(width = 1.5.dp.toPx()),
        )
        if (showScrews) {
            for (pos in screwPositions) {
                drawCircle(color = Color(0xFF1F1F26), radius = 4.2f, center = pos)
                drawCircle(
                    color = Color.White.copy(alpha = 0.18f),
                    radius = 4.2f,
                    center = pos,
                    style = Stroke(width = 0.9f),
                )
                drawLine(
                    color = Color.Black.copy(alpha = 0.75f),
                    start = Offset(pos.x - 2.3f, pos.y - 2.3f),
                    end = Offset(pos.x + 2.3f, pos.y + 2.3f),
                    strokeWidth = 1.2f,
                )
            }
        }
    }
}
