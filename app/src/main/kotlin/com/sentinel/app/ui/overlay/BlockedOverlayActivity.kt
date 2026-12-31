package com.sentinel.app.ui.overlay

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.sentinel.app.BlockerApplication
import com.sentinel.app.MainActivity
import com.sentinel.app.R
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.accessibility.BlockerAccessibilityService
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.rewire.RewireDecision
import com.sentinel.app.core.data.rewire.RewirePhase
import com.sentinel.app.core.data.rewire.RewireState
import kotlinx.coroutines.launch
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.FocusShieldTheme
import com.sentinel.app.ui.theme.resolveIsDarkTheme
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill

class BlockedOverlayActivity : ComponentActivity() {

    // singleTop: a second block while this screen is visible arrives via onNewIntent, so the
    // displayed target/reason must be state, not values captured once in onCreate.
    private var blockedTarget by mutableStateOf("Restricted Content")
    private var reason by mutableStateOf("Blocked by Sentinel to protect your focus.")
    private var blockedBrowserPkg by mutableStateOf<String?>(null)

    // Rewire Mode gate state (null = classic hard-block overlay)
    private var rewireState by mutableStateOf<RewireState?>(null)
    private var rewireTargetId by mutableStateOf<String?>(null)
    private var rewirePackageName by mutableStateOf<String?>(null)
    private var rewirePhase by mutableStateOf(RewirePhase.PHASE_1)
    private var rewireCountdownSec by mutableStateOf(0)
    private var rewireCooldownSec by mutableStateOf(0L)
    private var rewireWebUrl by mutableStateOf<String?>(null)
    private var rewirePassesRemaining by mutableStateOf(0)

    // Ignore transient focus loss right after launch (e.g. cold-start browser redirect trampoline).
    private var lastLaunchElapsedMs: Long = 0L

    private fun applyIntent(intent: Intent?) {
        lastLaunchElapsedMs = SystemClock.elapsedRealtime()
        intent?.getStringExtra(EXTRA_TARGET)?.let { blockedTarget = it }
        intent?.getStringExtra(EXTRA_REASON)?.let { reason = it }
        blockedBrowserPkg = intent?.getStringExtra(EXTRA_BLOCKED_BROWSER_PKG)

        val stateRaw = intent?.getStringExtra(EXTRA_REWIRE_STATE)
        rewireState = stateRaw?.let { runCatching { RewireState.valueOf(it) }.getOrNull() }
        rewireTargetId = intent?.getStringExtra(EXTRA_REWIRE_TARGET_ID)
        rewirePackageName = intent?.getStringExtra(EXTRA_REWIRE_PACKAGE)
        rewirePhase = RewirePhase.fromLevel(intent?.getIntExtra(EXTRA_REWIRE_PHASE, 1) ?: 1)
        rewireCountdownSec = intent?.getIntExtra(EXTRA_REWIRE_COUNTDOWN, 0) ?: 0
        rewireCooldownSec = intent?.getLongExtra(EXTRA_REWIRE_COOLDOWN, 0L) ?: 0L
        rewireWebUrl = intent?.getStringExtra(EXTRA_REWIRE_WEB_URL)
        rewirePassesRemaining = intent?.getIntExtra(EXTRA_REWIRE_PASSES, 0) ?: 0
    }

    private fun resumeTargetApp(pkg: String?) {
        if (!pkg.isNullOrBlank()) {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            if (launchIntent != null) {
                runCatching { startActivity(launchIntent) }
            }
        }
        finish()
    }

    private fun openWebFallback(url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri != null && (scheme == "https" || scheme == "http")) {
            val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(viewIntent) }
        }
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    private fun returnToBrowserSafeTab(browserPkg: String) {
        // Open one safe tab in the browser only when the user chooses to go back, so the browser
        // never fights this overlay for foreground focus during the initial block.
        val safeIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(BlockerAccessibilityService.SAFE_BROWSER_REDIRECT_URL),
        ).apply {
            setPackage(browserPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openedSafe = runCatching { startActivity(safeIntent) }.isSuccess
        if (!openedSafe) {
            val resumeIntent = packageManager.getLaunchIntentForPackage(browserPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            if (resumeIntent != null) {
                runCatching { startActivity(resumeIntent) }
            }
        }
        finish()
    }

    private fun applyCalmFadeTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            )
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (SystemClock.elapsedRealtime() - lastLaunchElapsedMs >= USER_LEAVE_GRACE_MS) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyCalmFadeTransition()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        applyIntent(intent)

        val container = (application as BlockerApplication).container
        val settingsRepo = container.settingsRepository
        val rewireRepo = container.rewireRepository

        setContent {
            val initialSettings = remember {
                BlockerRuntimeBridge.latestSettings.get() ?: FocusShieldSettings()
            }
            val settings by settingsRepo.settings.collectAsStateWithLifecycle(
                initialValue = initialSettings,
            )
            val isDark = resolveIsDarkTheme(settings.themeMode)
            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            FocusShieldTheme(themeMode = settings.themeMode) {
                BackHandler { goHome() }
                val activeRewireState = rewireState
                val activeTargetId = rewireTargetId
                if (activeRewireState != null && activeTargetId != null) {
                    RewireGateScreen(
                        displayName = blockedTarget,
                        state = activeRewireState,
                        phase = rewirePhase,
                        reason = reason,
                        initialCountdownSec = rewireCountdownSec,
                        initialCooldownRemainingSec = rewireCooldownSec,
                        webFallbackUrl = rewireWebUrl,
                        passesRemaining = rewirePassesRemaining,
                        onBackOutHome = ::goHome,
                        onSwapToWeb = ::openWebFallback,
                        onContinueMindful = { intention ->
                            lifecycleScope.launch {
                                rewireRepo.grantMindfulSession(activeTargetId, intention)
                                resumeTargetApp(rewirePackageName)
                            }
                        },
                        onConsumePass = { intention ->
                            lifecycleScope.launch {
                                rewireRepo.consumePass(activeTargetId, intention)
                                resumeTargetApp(rewirePackageName)
                            }
                        },
                        onLogSlip = { intention, hold48h ->
                            lifecycleScope.launch {
                                rewireRepo.recordSlip(activeTargetId, intention, hold48h)
                                resumeTargetApp(rewirePackageName)
                            }
                        },
                    )
                } else {
                    BlockedOverlayScreen(
                        blockedTarget = blockedTarget,
                        reason = reason,
                        motivationNote = settings.motivationNote,
                        blockedBrowserPkg = blockedBrowserPkg,
                        onReturnToBrowserSafeTab = { pkg -> returnToBrowserSafeTab(pkg) },
                        onGoHome = ::goHome,
                        onOpenFocusShield = {
                            val appIntent = Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            startActivity(appIntent)
                            finish()
                        },
                    )
                }
            }
        }
    }

    companion object {
        private const val USER_LEAVE_GRACE_MS = 1_500L
        private const val EXTRA_TARGET = "extra_blocked_target"
        private const val EXTRA_REASON = "extra_blocked_reason"
        private const val EXTRA_BLOCKED_BROWSER_PKG = "extra_blocked_browser_pkg"
        private const val EXTRA_REWIRE_STATE = "extra_rewire_state"
        private const val EXTRA_REWIRE_TARGET_ID = "extra_rewire_target_id"
        private const val EXTRA_REWIRE_PACKAGE = "extra_rewire_package"
        private const val EXTRA_REWIRE_PHASE = "extra_rewire_phase"
        private const val EXTRA_REWIRE_COUNTDOWN = "extra_rewire_countdown"
        private const val EXTRA_REWIRE_COOLDOWN = "extra_rewire_cooldown"
        private const val EXTRA_REWIRE_WEB_URL = "extra_rewire_web_url"
        private const val EXTRA_REWIRE_PASSES = "extra_rewire_passes"

        fun launchRewireGate(
            context: Context,
            packageName: String,
            displayName: String,
            decision: RewireDecision,
        ) {
            val intent = Intent(context, BlockedOverlayActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_TARGET, displayName)
                putExtra(EXTRA_REASON, decision.reason)
                putExtra(EXTRA_REWIRE_STATE, decision.state.name)
                putExtra(EXTRA_REWIRE_TARGET_ID, decision.targetId)
                putExtra(EXTRA_REWIRE_PACKAGE, packageName)
                putExtra(EXTRA_REWIRE_PHASE, decision.phase.level)
                putExtra(EXTRA_REWIRE_COUNTDOWN, decision.countdownSeconds)
                putExtra(EXTRA_REWIRE_COOLDOWN, decision.cooldownRemainingSeconds)
                putExtra(EXTRA_REWIRE_PASSES, decision.passesRemaining)
                if (!decision.webFallbackUrl.isNullOrBlank()) {
                    putExtra(EXTRA_REWIRE_WEB_URL, decision.webFallbackUrl)
                }
            }
            val options = ActivityOptions.makeCustomAnimation(
                context,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            ).toBundle()
            runCatching { context.startActivity(intent, options) }
        }

        fun launch(
            context: Context,
            blockedTarget: String,
            reason: String,
            blockedBrowserPkg: String? = null,
        ) {
            val intent = Intent(context, BlockedOverlayActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_TARGET, blockedTarget)
                putExtra(EXTRA_REASON, reason)
                if (!blockedBrowserPkg.isNullOrBlank()) {
                    putExtra(EXTRA_BLOCKED_BROWSER_PKG, blockedBrowserPkg)
                }
            }
            val options = ActivityOptions.makeCustomAnimation(
                context,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            ).toBundle()
            runCatching { context.startActivity(intent, options) }
        }
    }
}

@Composable
private fun BlockedOverlayScreen(
    blockedTarget: String,
    reason: String,
    motivationNote: String,
    blockedBrowserPkg: String?,
    onReturnToBrowserSafeTab: (String) -> Unit,
    onGoHome: () -> Unit,
    onOpenFocusShield: () -> Unit,
) {
    Scaffold(containerColor = FocusColors.Canvas) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                borderColor = FocusColors.Rose.copy(alpha = 0.55f),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF0A0B0D))
                            .border(1.5.dp, FocusColors.Rose.copy(alpha = 0.8f), RoundedCornerShape(20.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.sentinel_emblem),
                            contentDescription = "Sentinel logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    StatusPill(text = "SENTINEL BLOCKED", accentColor = FocusColors.Rose)

                    Text(
                        text = blockedTarget,
                        style = MaterialTheme.typography.headlineSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )

                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = FocusColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FocusColors.SurfaceElevated)
                            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                    ) {
                        Text(
                            text = "“$motivationNote”",
                            style = MaterialTheme.typography.bodyMedium,
                            color = FocusColors.TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    if (blockedBrowserPkg != null) {
                        GradientButton(
                            onClick = { onReturnToBrowserSafeTab(blockedBrowserPkg) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text("Back to Browser (Safe Tab)", fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = onGoHome,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = null,
                                tint = FocusColors.TextPrimary,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text("Return to Home Screen", color = FocusColors.TextPrimary)
                        }
                    } else {
                        GradientButton(
                            onClick = onGoHome,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text("Return to Home Screen", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenFocusShield,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                    ) {
                        Text("Open Sentinel", color = FocusColors.TextPrimary)
                    }
                }
            }
        }
    }
}
