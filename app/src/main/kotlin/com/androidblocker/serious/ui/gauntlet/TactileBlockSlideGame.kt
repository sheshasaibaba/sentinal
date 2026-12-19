package com.androidblocker.serious.ui.gauntlet

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Multi-tile sliding drag architecture adapted from SlideGrid (MIT License,
 * https://github.com/legoninjago161514-a11y/15-puzzle-solver — see project NOTICE).
 */
object SlidingPuzzleLogic {
    val SOLVED_BOARD: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7, 8, 0)

    fun isSolved(board: List<Int>): Boolean = board == SOLVED_BOARD

    fun countCorrectTiles(board: List<Int>): Int {
        var count = 0
        for (i in 0 until 8) {
            if (board.getOrNull(i) == i + 1) count++
        }
        return count
    }

    fun neighborsOf(index: Int): List<Int> {
        val row = index / 3
        val col = index % 3
        val result = ArrayList<Int>(4)
        if (row > 0) result.add((row - 1) * 3 + col)
        if (row < 2) result.add((row + 1) * 3 + col)
        if (col > 0) result.add(row * 3 + (col - 1))
        if (col < 2) result.add(row * 3 + (col + 1))
        return result
    }

    fun canMove(board: List<Int>, tileIndex: Int): Boolean {
        val emptyIndex = board.indexOf(0)
        if (emptyIndex == -1 || tileIndex !in 0..8) return false
        val r1 = tileIndex / 3
        val c1 = tileIndex % 3
        val r2 = emptyIndex / 3
        val c2 = emptyIndex % 3
        return abs(r1 - r2) + abs(c1 - c2) == 1
    }

    fun move(board: List<Int>, tileIndex: Int): List<Int> {
        if (!canMove(board, tileIndex)) return board
        val emptyIndex = board.indexOf(0)
        val mutable = board.toMutableList()
        mutable[emptyIndex] = mutable[tileIndex]
        mutable[tileIndex] = 0
        return mutable
    }

    /** A contiguous run of tiles (in the empty cell's row/column) that slide together by [dirCell]. */
    data class LineMove(val group: List<Int>, val dirCell: Int)

    /**
     * If [tileIndex] shares a row or column with the empty cell, returns every tile between it and
     * the empty cell (inclusive of the pressed tile) so a whole line can be dragged together 1:1.
     */
    fun lineToEmpty(board: List<Int>, tileIndex: Int): LineMove? {
        val empty = board.indexOf(0)
        if (empty == -1 || tileIndex !in 0..8 || tileIndex == empty) return null
        val sameRow = tileIndex / 3 == empty / 3
        val sameCol = tileIndex % 3 == empty % 3
        val dir = when {
            sameRow -> if (empty > tileIndex) 1 else -1
            sameCol -> if (empty > tileIndex) 3 else -3
            else -> return null
        }
        val group = ArrayList<Int>(3)
        var cursor = tileIndex
        while (cursor != empty) {
            group.add(cursor)
            cursor += dir
        }
        return LineMove(group, dir)
    }

    fun applyLine(board: List<Int>, move: LineMove): List<Int> {
        val next = board.toMutableList()
        for (g in move.group) next[g + move.dirCell] = board[g]
        next[move.group.first()] = 0
        return next
    }

    fun generateSolvableBoard(shuffleMoves: Int = 48, random: Random = Random.Default): List<Int> {
        var board = SOLVED_BOARD
        var lastEmpty = -1
        repeat(shuffleMoves) {
            val emptyIndex = board.indexOf(0)
            val candidates = neighborsOf(emptyIndex).filter { it != lastEmpty }
            val pick = candidates[random.nextInt(candidates.size)]
            lastEmpty = emptyIndex
            board = move(board, pick)
        }
        return if (isSolved(board)) move(board, 7) else board
    }

    fun generateSecureSolvableBoard(shuffleMoves: Int = 48, secureRandom: SecureRandom = SecureRandom()): List<Int> {
        var board = SOLVED_BOARD
        var lastEmpty = -1
        repeat(shuffleMoves) {
            val emptyIndex = board.indexOf(0)
            val candidates = neighborsOf(emptyIndex).filter { it != lastEmpty }
            val pick = candidates[secureRandom.nextInt(candidates.size)]
            lastEmpty = emptyIndex
            board = move(board, pick)
        }
        return if (isSolved(board)) move(board, 7) else board
    }
}

private enum class SlidePuzzleMode {
    WALNUT_AND_TITANIUM,
    EMBEDDED_IMAGE,
}

private data class ActiveDragSlide(
    val affectedIndices: Set<Int>,
    val orderedGroup: List<Int>,
    val dirCell: Int, // -1, +1, -3, +3
)

/**
 * Mini-Game 2: "Tactile Block Slide"
 * - Multi-tile sliding drag mechanics adapted from MIT-licensed SlideGrid.
 * - Solid 3D walnut-wood & brushed-titanium blocks inside a recessed machined hardware tray.
 * - True 1:1 finger-tracking GPU translation (single tile or whole row/column), velocity-aware
 *   spring snap on release, tap-to-slide support, and pointer consumption so vertical drags
 *   never conflict with a parent verticalScroll.
 */
@Composable
fun TactileBlockSlideGame(
    onSolved: () -> Unit,
    modifier: Modifier = Modifier,
    initialBoard: List<Int>? = null,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val secureRandom = remember { SecureRandom() }
    val scope = rememberCoroutineScope()
    val latestOnSolved by rememberUpdatedState(onSolved)

    val mode = remember {
        if (initialBoard != null) {
            SlidePuzzleMode.WALNUT_AND_TITANIUM
        } else if (secureRandom.nextBoolean()) {
            SlidePuzzleMode.EMBEDDED_IMAGE
        } else {
            SlidePuzzleMode.WALNUT_AND_TITANIUM
        }
    }
    var artwork by remember { mutableStateOf<SlicedPuzzleArtwork?>(null) }
    var board by remember {
        mutableStateOf(initialBoard ?: SlidingPuzzleLogic.generateSecureSolvableBoard(48, secureRandom))
    }
    var moves by remember { mutableIntStateOf(0) }
    var isViewingSolution by remember { mutableStateOf(false) }

    // Active drag & live normalized progress (0f..1f of one cell).
    // [dragProgressState] is read strictly inside graphicsLayer{} so 120fps dragging never recomposes tiles.
    val dragProgressState = remember { mutableFloatStateOf(0f) }
    var activeDrag by remember { mutableStateOf<ActiveDragSlide?>(null) }
    var settling by remember { mutableStateOf(false) }

    LaunchedEffect(mode) {
        if (mode == SlidePuzzleMode.EMBEDDED_IMAGE) {
            artwork = withContext(Dispatchers.IO) {
                PuzzleImageProvider.loadRandomSlicedArtwork(context, secureRandom)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { artwork = null }
    }

    val effectiveImageMode = mode == SlidePuzzleMode.EMBEDDED_IMAGE && artwork != null
    val correctCount = remember(board) { SlidingPuzzleLogic.countCorrectTiles(board) }

    val settle: (Boolean, Float) -> Unit = { commit, initialVelocityPerCell ->
        val currentDrag = activeDrag
        if (!settling && currentDrag != null) {
            settling = true
            scope.launch {
                try {
                    animate(
                        initialValue = dragProgressState.floatValue,
                        targetValue = if (commit) 1f else 0f,
                        initialVelocity = initialVelocityPerCell.coerceIn(-8f, 8f),
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = 760f,
                        ),
                    ) { value, _ ->
                        dragProgressState.floatValue = value.coerceIn(0f, 1.03f)
                    }

                    if (commit) {
                        val next = SlidingPuzzleLogic.applyLine(
                            board,
                            SlidingPuzzleLogic.LineMove(currentDrag.orderedGroup, currentDrag.dirCell),
                        )
                        Snapshot.withMutableSnapshot {
                            board = next
                            activeDrag = null
                            dragProgressState.floatValue = 0f
                        }
                        moves += 1
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (SlidingPuzzleLogic.isSolved(next)) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestOnSolved()
                        }
                    } else {
                        Snapshot.withMutableSnapshot {
                            activeDrag = null
                            dragProgressState.floatValue = 0f
                        }
                    }
                } finally {
                    settling = false
                }
            }
        }
    }
    val latestSettle by rememberUpdatedState(settle)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // HUD Row: Moves + Correct Counter + "Hold to View Solution" Eye Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(text = "Moves: $moves", accentColor = FocusColors.Cyan)
                StatusPill(text = "$correctCount/8", accentColor = FocusColors.Emerald)
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (isViewingSolution) FocusColors.Indigo.copy(alpha = 0.30f) else FocusColors.SurfaceElevated,
                    )
                    .border(
                        width = 1.dp,
                        color = if (isViewingSolution) FocusColors.Indigo else FocusColors.HairlineBorder,
                        shape = CircleShape,
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                isViewingSolution = true
                                tryAwaitRelease()
                                isViewingSolution = false
                            },
                        )
                    }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "Hold to view solution",
                        tint = if (isViewingSolution) FocusColors.Indigo else FocusColors.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Peek",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Machined Recessed Hardware Tray
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .recessedHardwareTray(cornerRadius = 18.dp, showScrews = true)
                .padding(14.dp),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("slide_puzzle_board")
                    .pointerInput(Unit) {
                        val gapPx = 6.dp.toPx()
                        val touchSlop = viewConfiguration.touchSlop

                        // Unified gesture engine:
                        // - Computes live stepPx INSIDE awaitEachGesture so size transitions never yield stale geometry.
                        // - Claims pointer down/move on any movable tile so parent verticalScroll never intercepts.
                        // - Moves single tile or full row/column 1:1 with the finger and springs cleanly on release.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (settling || isViewingSolution) return@awaitEachGesture

                            val boardWidthPx = size.width.toFloat()
                            if (boardWidthPx <= 0f) return@awaitEachGesture
                            val stepPx = (boardWidthPx + gapPx) / 3f

                            val col = (down.position.x / stepPx).toInt().coerceIn(0, 2)
                            val row = (down.position.y / stepPx).toInt().coerceIn(0, 2)
                            val touchedCell = row * 3 + col

                            val lineMove = SlidingPuzzleLogic.lineToEmpty(board, touchedCell)
                                ?: return@awaitEachGesture

                            down.consume()
                            activeDrag = ActiveDragSlide(
                                affectedIndices = lineMove.group.toSet(),
                                orderedGroup = lineMove.group,
                                dirCell = lineMove.dirCell,
                            )
                            dragProgressState.floatValue = 0f

                            val horizontal = abs(lineMove.dirCell) == 1
                            val sign = if (lineMove.dirCell > 0) 1f else -1f
                            val startPos = down.position
                            val velocityTracker = VelocityTracker().apply {
                                addPosition(down.uptimeMillis, down.position)
                            }
                            var maxTravel = 0f
                            var crossedHalfway = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    val velocity = velocityTracker.calculateVelocity()
                                    val axisVelPx = (if (horizontal) velocity.x else velocity.y) * sign
                                    val axisVelCells = axisVelPx / stepPx
                                    val p = dragProgressState.floatValue
                                    val isTap = maxTravel < touchSlop
                                    val shouldCommit = isTap ||
                                        p >= 0.35f ||
                                        (p >= 0.12f && axisVelPx > 240f)
                                    latestSettle(shouldCommit, if (isTap) 4.5f else axisVelCells)
                                    break
                                }

                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val totalDelta = change.position - startPos
                                val dist = totalDelta.getDistance()
                                if (dist > maxTravel) maxTravel = dist

                                val along = (if (horizontal) totalDelta.x else totalDelta.y) * sign
                                val nextP = (along / stepPx).coerceIn(0f, 1f)
                                if (!crossedHalfway && nextP >= 0.50f) {
                                    crossedHalfway = true
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (crossedHalfway && nextP < 0.35f) {
                                    crossedHalfway = false
                                }
                                dragProgressState.floatValue = nextP
                            }
                        }
                    },
            ) {
                val density = LocalDensity.current
                val gapPx = with(density) { 6.dp.toPx() }
                val totalPx = with(density) { maxWidth.toPx() }
                val cellPx = (totalPx - gapPx * 2f) / 3f
                val stepPx = cellPx + gapPx
                val cellDp = with(density) { cellPx.toDp() }

                // Subtle recessed slot grid etched into the empty tray bed
                for (slot in 0..8) {
                    val r = slot / 3
                    val c = slot % 3
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (c * stepPx).roundToInt(),
                                    y = (r * stepPx).roundToInt(),
                                )
                            }
                            .size(cellDp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0A0A0D))
                            .border(1.dp, Color.White.copy(alpha = 0.045f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (slot < 8) {
                            Text(
                                text = (slot + 1).toString(),
                                style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                                color = Color.White.copy(alpha = 0.08f),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // Physical sliding blocks 1..8 (GPU-translated 1:1 during drag)
                val currentDrag = activeDrag
                for (tileValue in 1..8) {
                    key(tileValue) {
                        val gridIndex = board.indexOf(tileValue)
                        val row = gridIndex / 3
                        val col = gridIndex % 3
                        val isInSolvedSlot = gridIndex == tileValue - 1
                        val isDraggingThisTile = currentDrag != null && gridIndex in currentDrag.affectedIndices

                        SolidSlideBlock(
                            tileValue = tileValue,
                            isSolvedSlot = isInSolvedSlot,
                            isBeingDragged = isDraggingThisTile,
                            imageSlice = if (effectiveImageMode) artwork?.tiles?.getOrNull(tileValue - 1) else null,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (col * stepPx).roundToInt(),
                                        y = (row * stepPx).roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    if (isDraggingThisTile) {
                                        val px = dragProgressState.floatValue * stepPx
                                        val horizontal = abs(currentDrag.dirCell) == 1
                                        val sign = if (currentDrag.dirCell > 0) 1f else -1f
                                        translationX = if (horizontal) px * sign else 0f
                                        translationY = if (!horizontal) px * sign else 0f
                                    } else {
                                        translationX = 0f
                                        translationY = 0f
                                    }
                                }
                                .size(cellDp),
                        )
                    }
                }
            }

            // Smooth "Hold to Peek" Solution Reference Overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = isViewingSolution,
                enter = fadeIn() + scaleIn(initialScale = 0.94f),
                exit = fadeOut() + scaleOut(targetScale = 0.94f),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FocusColors.Canvas.copy(alpha = 0.90f))
                        .border(1.5.dp, FocusColors.Indigo, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (effectiveImageMode && artwork != null) {
                        Image(
                            bitmap = artwork!!.fullImage,
                            contentDescription = "Solution Reference",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (r in 0..2) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    for (c in 0..2) {
                                        val v = r * 3 + c + 1
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (v <= 8) FocusColors.SurfaceElevated else Color.Transparent)
                                                .border(
                                                    1.dp,
                                                    if (v <= 8) FocusColors.Emerald.copy(alpha = 0.55f) else FocusColors.HairlineBorder,
                                                    RoundedCornerShape(8.dp),
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (v <= 8) {
                                                Text(
                                                    text = v.toString(),
                                                    style = MaterialTheme.typography.titleLarge.merge(TabularNumStyle),
                                                    color = FocusColors.Emerald,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp),
                    ) {
                        StatusPill(text = "REFERENCE PREVIEW", accentColor = FocusColors.Indigo)
                    }
                }
            }
        }

        Text(
            text = if (effectiveImageMode) {
                "Hold and drag any block smoothly toward the gap (a whole row slides together). Hold Peek for reference."
            } else {
                "Hold and drag blocks smoothly into order (1–8). Corner LEDs glow Emerald when locked."
            },
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )
    }
}

@Composable
private fun SolidSlideBlock(
    tileValue: Int,
    isSolvedSlot: Boolean,
    isBeingDragged: Boolean,
    imageSlice: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val blockShape = remember { RoundedCornerShape(10.dp) }
    val borderCol = when {
        isBeingDragged -> FocusColors.Cyan
        isSolvedSlot -> FocusColors.Emerald
        else -> FocusColors.HairlineBorder
    }

    Box(modifier = modifier) {
        // 3D Bottom Shadow Lip
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 4.dp)
                .clip(blockShape)
                .background(Color(0xFF040406)),
        )

        // Solid Tactile Walnut Wood & Brushed Titanium Block Face
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 4.dp)
                .clip(blockShape)
                .materialSurface(
                    shape = blockShape,
                    base = when {
                        isSolvedSlot -> Color(0xFF19362F)
                        tileValue % 2 == 0 -> Color(0xFF422C1D) // Rich oiled dark walnut
                        else -> Color(0xFF2B2C35)               // Anodized titanium
                    },
                    material = when {
                        isSolvedSlot -> SurfaceMaterial.BRUSHED_METAL
                        tileValue % 2 == 0 -> SurfaceMaterial.WALNUT_WOOD
                        else -> SurfaceMaterial.BRUSHED_METAL
                    },
                    seed = tileValue * 37,
                    glow = if (isBeingDragged) FocusColors.Cyan else null,
                    glowAlpha = if (isBeingDragged) 0.28f else 0f,
                    bevelIntensity = if (isBeingDragged) 1.35f else 1.05f,
                )
                .border(
                    width = if (isBeingDragged || isSolvedSlot) 1.5.dp else 1.dp,
                    color = borderCol,
                    shape = blockShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (imageSlice != null) {
                Image(
                    bitmap = imageSlice,
                    contentDescription = "Tile $tileValue",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(FocusColors.Canvas.copy(alpha = 0.78f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = tileValue.toString(),
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                        color = if (isSolvedSlot) FocusColors.Emerald else Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Text(
                    text = tileValue.toString(),
                    style = MaterialTheme.typography.headlineMedium.merge(TabularNumStyle),
                    color = if (isSolvedSlot) FocusColors.Emerald else FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Recessed corner LED indicator
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isSolvedSlot -> FocusColors.Emerald
                            isBeingDragged -> FocusColors.Cyan
                            else -> FocusColors.TextMuted.copy(alpha = 0.38f)
                        },
                    ),
            )
        }
    }
}
