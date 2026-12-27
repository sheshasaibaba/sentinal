package com.sentinel.app.ui.gauntlet

import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sentinel.app.util.ClipboardGuard
import com.sentinel.app.util.findActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sentinel.app.core.data.security.RecoveryTimerState
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import com.sentinel.app.util.DisabledTextToolbar
import com.sentinel.app.util.MotivationNotifier
import kotlinx.coroutines.delay
import java.security.SecureRandom
import kotlin.random.asKotlinRandom

private const val MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT = 5
private const val LOCKOUT_MS = 30_000L

enum class EasyChallenge { TACTILE_BLOCK_SLIDE, MEMORY_MATCH, SCHULTE_GRID, STROOP_CONFLICT }
enum class MediumChallenge { TRAFFIC_UNBLOCK, NEON_PULSE_LOCK, NEON_SYNTH_PAD, TILE_2048, MINI_SUDOKU }
enum class HardChallenge { NEON_PULSE_LOCK, NEON_SYNTH_PAD, TILE_2048, TRAFFIC_UNBLOCK }

/**
 * Guarantees 4 distinct, pure-skill tactile/arcade/puzzle games per unlock run (zero word trivia,
 * zero duplicate games in a single session, and no back-to-back repeats of Layer 2 or Layer 8).
 */
data class GauntletGameLineup(
    val layer2Easy: EasyChallenge,
    val layer4Medium: MediumChallenge,
    val layer6Medium: MediumChallenge,
    val layer8Hard: HardChallenge,
) {
    companion object {
        @Volatile
        private var lastGeneratedLineup: GauntletGameLineup? = null

        fun random(
            rng: SecureRandom = SecureRandom(),
            includeSudoku: Boolean = true,
            previous: GauntletGameLineup? = null,
        ): GauntletGameLineup {
            val kotlinRng = java.util.Random(rng.nextLong())
            val easyPool = EasyChallenge.entries.filter { it != previous?.layer2Easy }
                .ifEmpty { EasyChallenge.entries }
            val easy = easyPool[rng.nextInt(easyPool.size)]

            val hardPool = HardChallenge.entries.filter { it != previous?.layer8Hard }
                .ifEmpty { HardChallenge.entries }
            val hard = hardPool[rng.nextInt(hardPool.size)]

            val mediumPool = MediumChallenge.entries.filter { candidate ->
                (includeSudoku || candidate != MediumChallenge.MINI_SUDOKU) &&
                    candidate.name != hard.name
            }
            val mediums = mediumPool.shuffled(kotlinRng)
            return GauntletGameLineup(
                layer2Easy = easy,
                layer4Medium = mediums[0],
                layer6Medium = mediums[1],
                layer8Hard = hard,
            )
        }

        fun nextSessionLineup(includeSudoku: Boolean): GauntletGameLineup {
            val next = random(includeSudoku = includeSudoku, previous = lastGeneratedLineup)
            lastGeneratedLineup = next
            return next
        }
    }
}

/**
 * Returns true only if transforming [old] into [new] inserts at most 1 character.
 * Unlike a naive `new.length - old.length <= 1` check, this uses common-prefix/common-suffix
 * diffing so selecting existing text and pasting from an IME clipboard strip is also rejected.
 */
internal fun isSingleCharManualEdit(old: String, new: String): Boolean {
    if (old == new) return true
    var prefix = 0
    val minLen = minOf(old.length, new.length)
    while (prefix < minLen && old[prefix] == new[prefix]) {
        prefix++
    }
    var suffix = 0
    while (suffix < minLen - prefix &&
        old[old.length - 1 - suffix] == new[new.length - 1 - suffix]
    ) {
        suffix++
    }
    val insertedCount = new.length - prefix - suffix
    return insertedCount <= 1
}

/**
 * 9-Layer Unlock Gauntlet Screen:
 * Leaving this screen resets progress back to Layer 1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnlockGauntletScreen(
    actionDescription: String,
    verifyPassword: (String) -> Boolean,
    verifyPattern: (List<Int>) -> Boolean,
    persistedLockedUntilElapsedMs: Long = 0L,
    onFailedAttempt: (maxAttempts: Int, lockoutDurationMs: Long) -> Unit = { _, _ -> },
    onCredentialVerified: () -> Unit = {},
    hasRecoveryKeyConfigured: Boolean = false,
    recoveryTimer: RecoveryTimerState = RecoveryTimerState(),
    verifyRecoveryKey: (String) -> Boolean = { false },
    onStart24HourRecovery: () -> Unit = {},
    onRecoveryAuthorized: () -> Unit = {},
    includeSudokuInGauntlet: Boolean = false,
    motivationNote: String,
    onCancel: () -> Unit,
    onGauntletPassed: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentLayer by remember { mutableIntStateOf(1) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    // Bumped on every hard reset so ALL per-layer state (typed text, game progress) is discarded.
    var resetNonce by remember { mutableIntStateOf(0) }
    val effectiveLockedUntilElapsedMs = persistedLockedUntilElapsedMs
    // Fresh rotating mini-game lineup on every unlock attempt and every hard reset (no back-to-back repeats).
    val gameLineup = remember(resetNonce, includeSudokuInGauntlet) {
        GauntletGameLineup.nextSessionLineup(includeSudoku = includeSudokuInGauntlet)
    }

    val hardReset: (String?) -> Unit = { message ->
        currentLayer = 1
        errorMessage = message
        resetNonce += 1
    }

    // Registers a failed validation in DataStore so Back/Cancel or rotation cannot reset attempts.
    val registerFailure: () -> Unit = {
        onFailedAttempt(MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT, LOCKOUT_MS)
    }

    BackHandler { onCancel() }

    // Short ON_PAUSE grace window (4s) so an incoming call banner or quick notification shade
    // check does not wipe progress on a late step; fully leaving the app (ON_STOP) or pausing
    // longer than 4 seconds resets back to Step 1.
    var pausedAtElapsedMs by remember { mutableLongStateOf(0L) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (pausedAtElapsedMs == 0L) {
                        pausedAtElapsedMs = SystemClock.elapsedRealtime()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    val pausedAt = pausedAtElapsedMs
                    pausedAtElapsedMs = 0L
                    if (pausedAt != 0L && SystemClock.elapsedRealtime() - pausedAt > 4_000L) {
                        hardReset(null)
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    pausedAtElapsedMs = 0L
                    hardReset(null)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hide gauntlet contents from screenshots / the recents thumbnail and drop any copied password.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ClipboardGuard.clear(context)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    if (showRecoveryDialog) {
        CredentialRecoveryDialog(
            hasRecoveryKeyConfigured = hasRecoveryKeyConfigured,
            recoveryTimer = recoveryTimer,
            verifyRecoveryKey = verifyRecoveryKey,
            onStart24HourTimer = onStart24HourRecovery,
            onRecoveryAuthorized = {
                showRecoveryDialog = false
                onRecoveryAuthorized()
            },
            onDismiss = { showRecoveryDialog = false },
        )
    }

    Scaffold(
        containerColor = FocusColors.Canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = FocusColors.Canvas,
                    titleContentColor = FocusColors.TextPrimary,
                ),
                title = {
                    Column {
                        Text(
                            text = "9-Layer Unlock Gauntlet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = actionDescription,
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Cancel",
                            tint = FocusColors.TextPrimary,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Sleek 7-Step Segmented Progress Indicator
            SevenStepProgressBar(
                currentLayer = currentLayer,
                modifier = Modifier.testTag("gauntlet_7step_bar"),
            )

            androidx.compose.runtime.key(resetNonce) {
            AnimatedContent(
                targetState = currentLayer,
                transitionSpec = {
                    val forward = targetState >= initialState
                    (slideInHorizontally(tween(260)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(200)) { if (forward) -it / 5 else it / 5 } + fadeOut(tween(180)))
                },
                label = "gauntlet_layer_transition",
            ) { layer ->
                when (layer) {
                    1 -> Layer1PasswordStep(
                        verifyPassword = verifyPassword,
                        errorMessage = errorMessage,
                        lockedUntilElapsedMs = effectiveLockedUntilElapsedMs,
                        onForgotClick = { showRecoveryDialog = true },
                        onDisplayErrorOnly = { errorMessage = it },
                        onError = {
                            errorMessage = it
                            registerFailure()
                        },
                        onSuccess = {
                            errorMessage = null
                            onCredentialVerified()
                            currentLayer = 2
                        },
                    )
                    2 -> EasyTierGameStep(
                        layerNumber = 2,
                        challenge = gameLineup.layer2Easy,
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 3
                        },
                    )
                    3 -> LayerPatternStep(
                        verifyPattern = verifyPattern,
                        errorMessage = errorMessage,
                        onForgotClick = { showRecoveryDialog = true },
                        onError = {
                            registerFailure()
                            hardReset("Pattern did not match. Restarting from Layer 1.")
                        },
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 4
                        },
                    )
                    4 -> MediumTierGameStep(
                        layerNumber = 4,
                        challenge = gameLineup.layer4Medium,
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 5
                        },
                    )
                    5 -> LayerCaptchaStep(
                        errorMessage = errorMessage,
                        onError = {
                            registerFailure()
                            hardReset("Captcha mismatch. Restarting from Layer 1.")
                        },
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 6
                        },
                    )
                    6 -> MediumTierGameStep(
                        layerNumber = 6,
                        challenge = gameLineup.layer6Medium,
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 7
                        },
                    )
                    7 -> LayerMotivationStep(
                        motivationNote = motivationNote,
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 8
                        },
                    )
                    8 -> HardTierGameStep(
                        layerNumber = 8,
                        challenge = gameLineup.layer8Hard,
                        onSuccess = {
                            errorMessage = null
                            currentLayer = 9
                        },
                    )
                    9 -> LayerFinalLiquidStep(
                        errorMessage = errorMessage,
                        onError = { errorMessage = it },
                        onSuccess = onGauntletPassed,
                    )
                }
            }
            }

            Spacer(modifier = Modifier.height(4.dp))

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("gauntlet_go_back_safely"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = FocusColors.Emerald,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(
                    text = "Go back and keep Sentinel locked",
                    color = FocusColors.Emerald,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SevenStepProgressBar(
    currentLayer: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Layer $currentLayer of 9",
                style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
                color = FocusColors.Indigo,
                fontWeight = FontWeight.Bold,
            )
            StatusPill(text = "Leaving resets to Layer 1", accentColor = FocusColors.Amber)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (step in 1..9) {
                val color = when {
                    step < currentLayer -> FocusColors.Emerald
                    step == currentLayer -> FocusColors.Indigo
                    else -> FocusColors.HairlineBorder
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
    }
}

@Composable
private fun Layer1PasswordStep(
    verifyPassword: (String) -> Boolean,
    errorMessage: String?,
    lockedUntilElapsedMs: Long,
    onForgotClick: () -> Unit,
    onDisplayErrorOnly: (String) -> Unit,
    onError: (String) -> Unit,
    onSuccess: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = "Step 1: Master password",
                style = MaterialTheme.typography.titleLarge,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Enter your Master Password. Clipboard paste is disabled.",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )
            CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { next ->
                        if (isSingleCharManualEdit(input, next)) {
                            input = next
                        } else {
                            onDisplayErrorOnly("Clipboard paste is disabled. Type manually.")
                        }
                    },
                    label = { Text("Master Password", color = FocusColors.TextSecondary) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FocusColors.Indigo,
                        unfocusedBorderColor = FocusColors.HairlineBorder,
                        focusedTextColor = FocusColors.TextPrimary,
                        unfocusedTextColor = FocusColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("gauntlet_l1_password"),
                )
            }
            if (errorMessage != null) {
                Text(text = errorMessage, color = FocusColors.Rose, style = MaterialTheme.typography.bodySmall)
            }
            GradientButton(
                onClick = {
                    if (isVerifying) return@GradientButton
                    val waitMs = lockedUntilElapsedMs - SystemClock.elapsedRealtime()
                    if (waitMs > 0) {
                        onDisplayErrorOnly("Too many attempts. Try again in ${(waitMs + 999) / 1000}s.")
                    } else {
                        isVerifying = true
                        val candidate = input
                        scope.launch {
                            val matched = withContext(Dispatchers.Default) { verifyPassword(candidate) }
                            isVerifying = false
                            if (matched) {
                                onSuccess()
                            } else {
                                onError("Incorrect Master Password.")
                            }
                        }
                    }
                },
                enabled = !isVerifying,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isVerifying) "Verifying…" else "Verify Password", fontWeight = FontWeight.SemiBold)
            }
            TextButton(
                onClick = onForgotClick,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    text = "Forgot Password? (Recovery Passcode / 24h Lock)",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun LayerPatternStep(
    verifyPattern: (List<Int>) -> Boolean,
    errorMessage: String?,
    onForgotClick: () -> Unit,
    onError: (String) -> Unit,
    onSuccess: () -> Unit,
) {
    var isVerifying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Step 3: 3×3 pattern",
                    style = MaterialTheme.typography.titleLarge,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Trace your saved 3×3 pattern on the glowing grid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
            PatternLockCanvas(
                modifier = Modifier.size(280.dp),
                isError = errorMessage != null,
                onPatternCompleted = { drawn ->
                    if (isVerifying) return@PatternLockCanvas
                    isVerifying = true
                    scope.launch {
                        val matched = withContext(Dispatchers.Default) { verifyPattern(drawn) }
                        isVerifying = false
                        if (matched) {
                            onSuccess()
                        } else {
                            onError("Pattern did not match.")
                        }
                    }
                },
            )
            if (errorMessage != null) {
                Text(text = errorMessage, color = FocusColors.Rose, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onForgotClick) {
                Text(
                    text = "Forgot Pattern? (Recovery Passcode / 24h Lock)",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun LayerCaptchaStep(
    errorMessage: String?,
    onError: (String) -> Unit,
    onSuccess: () -> Unit,
) {
    val secureRandom = remember { SecureRandom().asKotlinRandom() }
    var seed by remember { mutableIntStateOf(secureRandom.nextInt()) }
    var code by remember { mutableStateOf(CaptchaGenerator.generateCode(random = secureRandom)) }
    var answer by remember { mutableStateOf("") }

    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Step 5: Quick code check",
                        style = MaterialTheme.typography.titleLarge,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Type the 6 characters shown below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.TextSecondary,
                    )
                }
                IconButton(
                    onClick = {
                        seed = secureRandom.nextInt()
                        code = CaptchaGenerator.generateCode(random = secureRandom)
                        answer = ""
                    },
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh captcha", tint = FocusColors.Indigo)
                }
            }

            CaptchaCanvas(code = code, seed = seed)

            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it.uppercase().take(8) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                label = { Text("Enter captcha code", color = FocusColors.TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = FocusColors.Indigo,
                    unfocusedBorderColor = FocusColors.HairlineBorder,
                    focusedTextColor = FocusColors.TextPrimary,
                    unfocusedTextColor = FocusColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (errorMessage != null) {
                Text(text = errorMessage, color = FocusColors.Rose, style = MaterialTheme.typography.bodySmall)
            }
            GradientButton(
                onClick = {
                    if (answer.trim().equals(code, ignoreCase = true)) {
                        onSuccess()
                    } else {
                        onError("Captcha mismatch. Regenerating challenge.")
                        seed = secureRandom.nextInt()
                        code = CaptchaGenerator.generateCode(random = secureRandom)
                        answer = ""
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Verify Captcha", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EasyTierGameStep(
    layerNumber: Int,
    challenge: EasyChallenge,
    onSuccess: () -> Unit,
) {
    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (challenge) {
                        EasyChallenge.TACTILE_BLOCK_SLIDE -> "Step $layerNumber: Sliding puzzle"
                        EasyChallenge.MEMORY_MATCH -> "Step $layerNumber: Memory match"
                        EasyChallenge.SCHULTE_GRID -> "Step $layerNumber: 1-to-25 number grid"
                        EasyChallenge.STROOP_CONFLICT -> "Step $layerNumber: Color focus match"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(text = "EASY", accentColor = FocusColors.Emerald)
            }
            when (challenge) {
                EasyChallenge.TACTILE_BLOCK_SLIDE -> TactileBlockSlideGame(onSolved = onSuccess)
                EasyChallenge.MEMORY_MATCH -> MemoryMatchGame(onCompleted = onSuccess)
                EasyChallenge.SCHULTE_GRID -> SchulteGridGame(onCompleted = onSuccess)
                EasyChallenge.STROOP_CONFLICT -> StroopConflictGame(onCompleted = onSuccess)
            }
        }
    }
}

@Composable
private fun MediumTierGameStep(
    layerNumber: Int,
    challenge: MediumChallenge,
    onSuccess: () -> Unit,
) {
    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (challenge) {
                        MediumChallenge.TRAFFIC_UNBLOCK -> "Step $layerNumber: Traffic unblock (×3)"
                        MediumChallenge.NEON_PULSE_LOCK -> "Step $layerNumber: Neon pulse lock"
                        MediumChallenge.NEON_SYNTH_PAD -> "Step $layerNumber: Neon memory pad"
                        MediumChallenge.TILE_2048 -> "Step $layerNumber: 2048 (reach 128)"
                        MediumChallenge.MINI_SUDOKU -> "Step $layerNumber: Mini Sudoku 6×6"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(text = "MEDIUM", accentColor = FocusColors.Amber)
            }
            when (challenge) {
                MediumChallenge.TRAFFIC_UNBLOCK -> TrafficUnblockGame(onSolved = onSuccess)
                MediumChallenge.NEON_PULSE_LOCK -> NeonPulseLockGame(onCompleted = onSuccess)
                MediumChallenge.NEON_SYNTH_PAD -> NeonSynthPadGame(onCompleted = onSuccess)
                MediumChallenge.TILE_2048 -> Tile2048Game(onCompleted = onSuccess)
                MediumChallenge.MINI_SUDOKU -> MiniSudokuGame(onSolved = onSuccess)
            }
        }
    }
}

@Composable
private fun HardTierGameStep(
    layerNumber: Int,
    challenge: HardChallenge,
    onSuccess: () -> Unit,
) {
    ShadcnCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (challenge) {
                        HardChallenge.NEON_SYNTH_PAD -> "Step $layerNumber: Neon memory pad"
                        HardChallenge.NEON_PULSE_LOCK -> "Step $layerNumber: Neon pulse lock"
                        HardChallenge.TILE_2048 -> "Step $layerNumber: 2048 (reach 128)"
                        HardChallenge.TRAFFIC_UNBLOCK -> "Step $layerNumber: Traffic unblock (×3)"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(text = "HARD", accentColor = FocusColors.Rose)
            }
            when (challenge) {
                HardChallenge.NEON_SYNTH_PAD -> NeonSynthPadGame(onCompleted = onSuccess)
                HardChallenge.NEON_PULSE_LOCK -> NeonPulseLockGame(onCompleted = onSuccess)
                HardChallenge.TILE_2048 -> Tile2048Game(onCompleted = onSuccess)
                HardChallenge.TRAFFIC_UNBLOCK -> TrafficUnblockGame(onSolved = onSuccess)
            }
        }
    }
}

/**
 * Layer 7 — 30-second Reflection with 3 Rotating Motivational Cards (one every 10 seconds):
 * Card 1 (0–10s): User's personal Purpose & Motivation Note
 * Card 2 (10–20s): Habits & Discipline reflection
 * Card 3 (20–30s): Winning vs. Wasting Time reflection
 */
@Composable
private fun LayerMotivationStep(
    motivationNote: String,
    onSuccess: () -> Unit,
) {
    val context = LocalContext.current
    var remainingSeconds by remember { mutableIntStateOf(30) }

    val cards = remember(motivationNote) {
        listOf(
            Triple(
                "CARD 1 OF 3 • YOUR VOW",
                "Remember Why You Started",
                "“$motivationNote”",
            ),
            Triple(
                "CARD 2 OF 3 • HABITS & DISCIPLINE",
                "Systems Beat Impulses",
                "“You do not rise to the level of your goals. You fall to the level of your systems.” — James Clear",
            ),
            Triple(
                "CARD 3 OF 3 • TIME IS YOUR LIFE",
                "Discipline Over Wasting Time",
                "“How we spend our days is, of course, how we spend our lives. Winning requires protecting your attention when it's hardest.”",
            ),
        )
    }

    // 0..9s elapsed -> card 0; 10..19s elapsed -> card 1; 20..30s elapsed -> card 2
    val elapsedSeconds = (30 - remainingSeconds).coerceIn(0, 30)
    val cardIndex = (elapsedSeconds / 10).coerceIn(0, cards.lastIndex)

    LaunchedEffect(Unit) {
        MotivationNotifier.sendPurposeReminder(context, motivationNote)
        while (remainingSeconds > 0) {
            delay(1_000L)
            remainingSeconds -= 1
        }
    }

    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = FocusColors.Indigo.copy(alpha = 0.6f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = FocusColors.Amber,
                modifier = Modifier.size(34.dp),
            )

            // 3 Card Pips (flashes every 10s)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until 3) {
                    Box(
                        modifier = Modifier
                            .size(width = if (i == cardIndex) 28.dp else 10.dp, height = 6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    i < cardIndex -> FocusColors.Emerald
                                    i == cardIndex -> FocusColors.Amber
                                    else -> FocusColors.HairlineBorder
                                },
                            ),
                    )
                }
            }

            AnimatedContent(
                targetState = cardIndex,
                transitionSpec = {
                    (slideInHorizontally(tween(320)) { it / 4 } + fadeIn(tween(280))) togetherWith
                        (slideOutHorizontally(tween(240)) { -it / 4 } + fadeOut(tween(220)))
                },
                label = "motivation_card_rotate",
            ) { idx ->
                val (badge, heading, quote) = cards[idx]
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatusPill(text = badge, accentColor = FocusColors.Amber)
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleLarge,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(FocusColors.SurfaceElevated)
                            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(14.dp))
                            .padding(18.dp),
                    ) {
                        Text(
                            text = quote,
                            style = MaterialTheme.typography.bodyLarge,
                            color = FocusColors.TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Text(
                text = if (remainingSeconds > 0) "Reflect for ${remainingSeconds}s" else "Reflection complete",
                style = MaterialTheme.typography.headlineMedium.merge(TabularNumStyle),
                color = if (remainingSeconds > 0) FocusColors.Amber else FocusColors.Emerald,
                fontWeight = FontWeight.Bold,
            )
            GradientButton(
                onClick = onSuccess,
                enabled = remainingSeconds == 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (remainingSeconds > 0) "Continue (${remainingSeconds}s)" else "Continue to Layer 8 (Hard)",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LayerFinalLiquidStep(
    errorMessage: String?,
    onError: (String) -> Unit,
    onSuccess: () -> Unit,
) {
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = FocusColors.Cyan.copy(alpha = 0.55f),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Step 9: Hold to fill and confirm",
                style = MaterialTheme.typography.titleLarge,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            LiquidNeonRechargeStep(
                errorMessage = errorMessage,
                onError = onError,
                onCompleted = onSuccess,
            )
        }
    }
}
