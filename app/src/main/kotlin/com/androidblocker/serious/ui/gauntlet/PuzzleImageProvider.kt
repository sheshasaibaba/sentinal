package com.androidblocker.serious.ui.gauntlet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.androidblocker.serious.R
import java.security.SecureRandom

data class SlicedPuzzleArtwork(
    val fullImage: ImageBitmap,
    val tiles: List<ImageBitmap>, // 8 tiles for indices 0..7 (representing numbers 1..8)
)

object PuzzleImageProvider {
    // TODO: Add your custom square PNG/WebP/JPG images here in res/drawable/
    @DrawableRes
    val puzzleDrawables: List<Int> = listOf(
        R.drawable.puzzle_art_1,
        R.drawable.puzzle_art_2,
    )

    fun loadRandomSlicedArtwork(
        context: Context,
        random: SecureRandom = SecureRandom(),
        targetSizePx: Int = 540,
    ): SlicedPuzzleArtwork? {
        if (puzzleDrawables.isEmpty()) return null
        val resId = puzzleDrawables[random.nextInt(puzzleDrawables.size)]
        return loadSlicedArtwork(context, resId, targetSizePx)
    }

    fun loadSlicedArtwork(
        context: Context,
        @DrawableRes resId: Int,
        targetSizePx: Int = 540,
    ): SlicedPuzzleArtwork? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, boundsOpts)

            val rawMin = minOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (rawMin / (sampleSize * 2) >= targetSizePx) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565 // 50% less RAM for opaque photos
            }
            val decoded = BitmapFactory.decodeResource(context.resources, resId, decodeOpts)
                ?: return null

            val cropSize = minOf(decoded.width, decoded.height)
            val startX = (decoded.width - cropSize) / 2
            val startY = (decoded.height - cropSize) / 2
            val square = Bitmap.createBitmap(decoded, startX, startY, cropSize, cropSize)
            if (square !== decoded) decoded.recycle()

            val scaledSize = (targetSizePx / 3) * 3 // Divisible evenly by 3
            val scaled = Bitmap.createScaledBitmap(square, scaledSize, scaledSize, true)
            if (scaled !== square) square.recycle()

            val tileSize = scaledSize / 3
            val tiles = ArrayList<ImageBitmap>(8)
            for (i in 0 until 8) {
                val r = i / 3
                val c = i % 3
                val slice = Bitmap.createBitmap(scaled, c * tileSize, r * tileSize, tileSize, tileSize)
                tiles.add(slice.asImageBitmap())
            }
            val fullImage = scaled.asImageBitmap()
            SlicedPuzzleArtwork(fullImage = fullImage, tiles = tiles)
        }.getOrNull()
    }
}
