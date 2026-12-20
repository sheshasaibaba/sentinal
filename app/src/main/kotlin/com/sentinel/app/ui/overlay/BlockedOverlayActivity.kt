package com.sentinel.app.ui.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import com.sentinel.app.BlockerApplication
import com.sentinel.app.MainActivity
import com.sentinel.app.R
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.accessibility.BlockerAccessibilityService
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.FocusShieldTheme
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill

class BlockedOverlayActivity : ComponentActivity() {

    // singleTop: a second block while this screen is visible arrives via onNewIntent, so the
    // displayed target/reason must be state, not values captured once in onCreate.
    private var blockedTarget by mutableStateOf("Restricted Content")
    private var reason by mutableStateOf("Blocked by Sentinel to protect your focus.")
    private var blockedBrowserPkg by mutableStateOf<String?>(null)

    private fun applyIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TARGET)?.let { blockedTarget = it }
        intent?.getStringExtra(EXTRA_REASON)?.let { reason = it }
        blockedBrowserPkg = intent?.getStringExtra(EXTRA_BLOCKED_BROWSER_PKG)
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
        // BlockerAccessibilityService already switched the browser onto 1 safe tab before showing
        // this overlay. Re-launch/resume the browser task instead of firing a second ACTION_VIEW
        // intent so we never open a duplicate second tab.
        val resumeIntent = packageManager.getLaunchIntentForPackage(browserPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        if (resumeIntent != null) {
            runCatching { startActivity(resumeIntent) }
        }
        finish()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        applyIntent(intent)

        val settingsRepo = (application as BlockerApplication).container.settingsRepository

        setContent {
            val initialSettings = remember {
                BlockerRuntimeBridge.latestSettings.get() ?: FocusShieldSettings()
            }
            val settings by settingsRepo.settings.collectAsStateWithLifecycle(
                initialValue = initialSettings,
            )
            FocusShieldTheme {
                BackHandler { goHome() }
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

    companion object {
        private const val EXTRA_TARGET = "extra_blocked_target"
        private const val EXTRA_REASON = "extra_blocked_reason"
        private const val EXTRA_BLOCKED_BROWSER_PKG = "extra_blocked_browser_pkg"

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
            runCatching { context.startActivity(intent) }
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
