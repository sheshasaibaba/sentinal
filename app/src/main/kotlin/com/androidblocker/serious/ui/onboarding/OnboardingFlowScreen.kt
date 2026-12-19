package com.androidblocker.serious.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.androidblocker.serious.R
import com.androidblocker.serious.core.data.security.RecoveryKeyGenerator
import com.androidblocker.serious.ui.gauntlet.PatternLockCanvas
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.GradientButton
import com.androidblocker.serious.ui.theme.ShadcnCard
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle
import com.androidblocker.serious.util.MotivationNotifier

/**
 * Clean, non-bloated 5-page onboarding flow:
 * 1. Startup Purpose
 * 2. Why Each Feature Exists & Privacy Disclosure
 * 3. Master Password + Confirm (with "Set up later")
 * 4. 3x3 Pattern Draw + Confirm (with "Set up later")
 * 5. 7-Step Unlock Briefing + Real Android Notification
 */
@Composable
fun OnboardingFlowScreen(
    onComplete: (masterPassword: String?, unlockPattern: List<Int>?, recoveryKey: String?) -> Unit,
) {
    val context = LocalContext.current
    var page by remember { mutableIntStateOf(1) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var confirmedPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    val recoveryKey = remember { RecoveryKeyGenerator.generate() }
    var skippedCredentials by remember { mutableStateOf(false) }

    val finishOnboarding: () -> Unit = {
        MotivationNotifier.sendOnboardingBriefing(context)
        if (skippedCredentials || password.length < 4 || confirmedPattern.size < 4) {
            onComplete(null, null, null)
        } else {
            onComplete(password, confirmedPattern, recoveryKey)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        finishOnboarding()
    }

    BackHandler(enabled = page > 1) {
        page = if (page == 6 && skippedCredentials) 2 else page - 1
    }

    Scaffold(containerColor = FocusColors.Canvas) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            // Top 6-step minimalist progress bar
            OnboardingStepBar(currentStep = page, totalSteps = 6)
            Spacer(modifier = Modifier.height(16.dp))

            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it / 3 } + fadeOut())
                    } else {
                        (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { it / 3 } + fadeOut())
                    }
                },
                modifier = Modifier.weight(1f),
                label = "onboarding_page",
            ) { currentPage ->
                when (currentPage) {
                    1 -> WelcomePurposePage(
                        onNext = { page = 2 },
                    )
                    2 -> FeaturesPurposePage(
                        onBack = { page = 1 },
                        onNext = { page = 3 },
                    )
                    3 -> PasswordSetupPage(
                        password = password,
                        confirmPassword = confirmPassword,
                        onPasswordChange = { password = it },
                        onConfirmPasswordChange = { confirmPassword = it },
                        showSkip = true,
                        onSkip = {
                            skippedCredentials = true
                            page = 6
                        },
                        onBack = { page = 2 },
                        onNext = {
                            skippedCredentials = false
                            page = 4
                        },
                    )
                    4 -> PatternSetupPage(
                        firstPattern = firstPattern,
                        confirmedPattern = confirmedPattern,
                        onFirstPatternDrawn = { firstPattern = it },
                        onConfirmedPattern = { confirmedPattern = it },
                        onResetPattern = {
                            firstPattern = emptyList()
                            confirmedPattern = emptyList()
                        },
                        showSkip = true,
                        onSkip = {
                            skippedCredentials = true
                            page = 6
                        },
                        onBack = { page = 3 },
                        onNext = {
                            skippedCredentials = false
                            page = 5
                        },
                    )
                    5 -> RecoveryKeySavePage(
                        recoveryKey = recoveryKey,
                        finishLabel = "I Saved My Recovery Passcode",
                        onBack = { page = 4 },
                        onFinish = { page = 6 },
                    )
                    6 -> SevenStepBriefingPage(
                        credentialsConfigured = !skippedCredentials && password.length >= 4 && confirmedPattern.size >= 4,
                        onBack = { page = if (skippedCredentials) 2 else 5 },
                        onFinish = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                finishOnboarding()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingStepBar(
    currentStep: Int,
    totalSteps: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Sentinel",
                style = MaterialTheme.typography.labelLarge,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Step $currentStep of $totalSteps",
                style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                color = FocusColors.TextSecondary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (step in 1..totalSteps) {
                val color = when {
                    step < currentStep -> FocusColors.Emerald
                    step == currentStep -> FocusColors.Indigo
                    else -> FocusColors.HairlineBorder
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomePurposePage(
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0A0B0D))
                    .border(1.5.dp, FocusColors.Indigo.copy(alpha = 0.7f), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.sentinel_emblem),
                    contentDescription = "Sentinel logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Text(
                text = "Reclaim Your Focus.",
                style = MaterialTheme.typography.headlineLarge,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "Sentinel stops impulsive scrolling and app relapses with real, on-device friction—so your future self stays in charge.",
                style = MaterialTheme.typography.bodyLarge,
                color = FocusColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(text = "100% On-Device", accentColor = FocusColors.Emerald)
                StatusPill(text = "Zero Telemetry", accentColor = FocusColors.Indigo)
                StatusPill(text = "7-Layer Friction", accentColor = FocusColors.Violet)
            }
        }

        GradientButton(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .testTag("onboarding_next_1"),
        ) {
            Text("Next", fontWeight = FontWeight.SemiBold)
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@Composable
private fun FeaturesPurposePage(
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Why Each Layer Exists",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Every permission runs strictly on-device with no Sentinel server or telemetry. Blocked DNS queries never leave your phone; allowed DNS lookups forward directly to your network's DNS (with Cloudflare/Google fallback).",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            Spacer(modifier = Modifier.height(4.dp))

            FeatureReasonCard(
                icon = Icons.Default.Timer,
                title = "Daily App Timers (Usage Access)",
                purpose = "Tracks daily foreground time per app and blocks it automatically once your allowance hits zero.",
            )
            FeatureReasonCard(
                icon = Icons.Default.PrivacyTip,
                title = "Play Store & Anti-Tamper Guard (Accessibility)",
                purpose = "Stops impulsive re-downloads of blocked apps in Play Store and prevents bypassing Sentinel in Settings while locked.",
            )
            FeatureReasonCard(
                icon = Icons.Default.VpnLock,
                title = "All-Browser Website Blocker (Local DNS VPN)",
                purpose = "Runs an on-device DNS sinkhole (0.0.0.0) so blocked sites stay blocked across Chrome, Brave, Firefox, Edge, and WebViews while allowed queries resolve normally via your network's DNS.",
            )
            FeatureReasonCard(
                icon = Icons.Default.AdminPanelSettings,
                title = "Uninstall Protection (Device Admin)",
                purpose = "Optional lock that disables the Android Uninstall button while Strict Lock is active.",
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.height(50.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = FocusColors.TextPrimary)
            }
            GradientButton(
                onClick = onNext,
                modifier = Modifier
                    .weight(1f)
                    .testTag("onboarding_next_2"),
            ) {
                Text("I Understand — Next", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FeatureReasonCard(
    icon: ImageVector,
    title: String,
    purpose: String,
) {
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = FocusColors.Indigo,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = purpose,
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
fun PasswordSetupPage(
    password: String,
    confirmPassword: String,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    showSkip: Boolean,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    backLabel: String? = null,
) {
    var showPassword by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val passwordsMatch = password.length >= 4 && password == confirmPassword

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = FocusColors.Indigo, modifier = Modifier.size(32.dp))
                if (showSkip) {
                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.testTag("onboarding_skip_password"),
                    ) {
                        Text("Set up later", color = FocusColors.TextSecondary)
                    }
                }
            }

            Text(
                text = "Create Master Password",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "This is Layer 1 whenever you want to change or lower your shield later.",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FocusColors.Amber.copy(alpha = 0.12f))
                    .border(1.dp, FocusColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                Text(
                    text = "Important: If you forget your Password or Pattern later, recovery requires either your 16-character Recovery Passcode (shown after setup) or waiting out an unskippable 24-hour Recovery Lock.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextPrimary,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            OutlinedTextField(
                value = password,
                onValueChange = {
                    onPasswordChange(it)
                    errorMessage = null
                },
                label = { Text("Master Password (min 4 chars)", color = FocusColors.TextSecondary) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle password",
                            tint = FocusColors.TextSecondary,
                        )
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = FocusColors.SurfaceCard,
                    unfocusedContainerColor = FocusColors.SurfaceCard,
                    focusedBorderColor = FocusColors.Indigo,
                    unfocusedBorderColor = FocusColors.HairlineBorder,
                    focusedTextColor = FocusColors.TextPrimary,
                    unfocusedTextColor = FocusColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth().testTag("setup_password_input"),
            )

            OutlinedTextField(
                value = confirmPassword,
                onValueChange = {
                    onConfirmPasswordChange(it)
                    errorMessage = null
                },
                label = { Text("Confirm Master Password", color = FocusColors.TextSecondary) },
                singleLine = true,
                visualTransformation = if (showConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showConfirm = !showConfirm }) {
                        Icon(
                            imageVector = if (showConfirm) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle confirm password",
                            tint = FocusColors.TextSecondary,
                        )
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = FocusColors.SurfaceCard,
                    unfocusedContainerColor = FocusColors.SurfaceCard,
                    focusedBorderColor = if (passwordsMatch) FocusColors.Emerald else FocusColors.Indigo,
                    unfocusedBorderColor = FocusColors.HairlineBorder,
                    focusedTextColor = FocusColors.TextPrimary,
                    unfocusedTextColor = FocusColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth().testTag("setup_confirm_password_input"),
            )

            if (passwordsMatch) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FocusColors.Emerald, modifier = Modifier.size(18.dp))
                    Text("Passwords match", style = MaterialTheme.typography.labelMedium, color = FocusColors.Emerald)
                }
            }

            if (errorMessage != null) {
                Text(text = errorMessage!!, style = MaterialTheme.typography.bodySmall, color = FocusColors.Rose)
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GradientButton(
                onClick = {
                    when {
                        password.length < 4 -> errorMessage = "Password must be at least 4 characters."
                        password != confirmPassword -> errorMessage = "Passwords do not match."
                        else -> onNext()
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("setup_password_next"),
            ) {
                Text("Continue to 3×3 Pattern", fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
            ) {
                Text(backLabel ?: "Go Back", color = FocusColors.TextSecondary)
            }
        }
    }
}

@Composable
fun PatternSetupPage(
    firstPattern: List<Int>,
    confirmedPattern: List<Int>,
    onFirstPatternDrawn: (List<Int>) -> Unit,
    onConfirmedPattern: (List<Int>) -> Unit,
    onResetPattern: () -> Unit,
    showSkip: Boolean,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    nextLabel: String = "Next",
    backLabel: String? = null,
) {
    // stage 1 = Draw original pattern, stage 2 = Confirm pattern
    var patternStage by remember { mutableIntStateOf(if (confirmedPattern.size >= 4) 2 else 1) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var canvasResetTrigger by remember { mutableIntStateOf(0) }

    val hasOriginal = firstPattern.size >= 4
    val isConfirmed = confirmedPattern.size >= 4

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = when {
                        patternStage == 2 && isConfirmed -> "Pattern Confirmed"
                        patternStage == 2 -> "Step 2: Confirm Pattern"
                        hasOriginal -> "Pattern Ready (${firstPattern.size} dots)"
                        else -> "Step 1: Draw 3×3 Pattern"
                    },
                    accentColor = when {
                        patternStage == 2 && isConfirmed -> FocusColors.Emerald
                        patternStage == 1 && hasOriginal -> FocusColors.Emerald
                        else -> FocusColors.Indigo
                    },
                )
                if (showSkip) {
                    TextButton(onClick = onSkip) {
                        Text("Set up later", color = FocusColors.TextSecondary)
                    }
                }
            }

            Text(
                text = when {
                    patternStage == 2 && isConfirmed -> "Pattern Confirmed!"
                    patternStage == 2 -> "Confirm Your Pattern"
                    else -> "Set 3×3 Unlock Pattern"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = if (patternStage == 1) {
                    "Connect at least 4 dots. Review your pattern or clear & redraw before continuing."
                } else {
                    "Draw the same pattern again to confirm, or go back to change your original pattern."
                },
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(6.dp))

            PatternLockCanvas(
                modifier = Modifier.size(280.dp),
                isError = errorMessage != null,
                resetTrigger = canvasResetTrigger,
                onPatternCompleted = { drawn ->
                    if (drawn.size < 4) {
                        errorMessage = "Connect at least 4 dots."
                        if (patternStage == 1) onResetPattern() else onConfirmedPattern(emptyList())
                        return@PatternLockCanvas
                    }
                    if (patternStage == 1) {
                        errorMessage = null
                        onFirstPatternDrawn(drawn)
                    } else {
                        if (drawn == firstPattern) {
                            errorMessage = null
                            onConfirmedPattern(drawn)
                        } else {
                            errorMessage = "Pattern didn't match. Clear & redraw to try again."
                            onConfirmedPattern(emptyList())
                        }
                    }
                },
            )

            if ((patternStage == 1 && (hasOriginal || errorMessage != null)) ||
                (patternStage == 2 && (isConfirmed || errorMessage != null))
            ) {
                TextButton(
                    onClick = {
                        errorMessage = null
                        if (patternStage == 1) {
                            onResetPattern()
                        } else {
                            onConfirmedPattern(emptyList())
                        }
                        canvasResetTrigger += 1
                    },
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        tint = FocusColors.TextSecondary,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    Text("Clear & Redraw Pattern", color = FocusColors.TextSecondary)
                }
            }

            if (errorMessage != null) {
                Text(text = errorMessage!!, style = MaterialTheme.typography.bodySmall, color = FocusColors.Rose)
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (patternStage == 1) {
                GradientButton(
                    onClick = {
                        errorMessage = null
                        onConfirmedPattern(emptyList())
                        patternStage = 2
                        canvasResetTrigger += 1
                    },
                    enabled = hasOriginal,
                    modifier = Modifier.fillMaxWidth().testTag("setup_pattern_to_confirm"),
                ) {
                    Text("Next — Confirm Pattern", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                ) {
                    Text(backLabel ?: "Go Back", color = FocusColors.TextSecondary)
                }
            } else {
                GradientButton(
                    onClick = onNext,
                    enabled = isConfirmed,
                    modifier = Modifier.fillMaxWidth().testTag("setup_pattern_next"),
                ) {
                    Text(nextLabel, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = {
                        errorMessage = null
                        onResetPattern()
                        patternStage = 1
                        canvasResetTrigger += 1
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                ) {
                    Text("Back to Original Pattern", color = FocusColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun SevenStepBriefingPage(
    credentialsConfigured: Boolean,
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    val steps = listOf(
        "1" to "Master Password (clipboard paste disabled)",
        "2" to "3×3 Glowing Pattern Lock",
        "3" to "Visual Alphanumeric Captcha",
        "4" to "Neon Memory Matrix (3 escalating rounds)",
        "5" to "Purpose Note + 30-second reflection",
        "6" to "3×3 Sliding Tile Puzzle",
        "7" to "90-second cooldown + exact confirmation phrase",
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = FocusColors.Amber)
                StatusPill(
                    text = if (credentialsConfigured) "Credentials Saved" else "Setup Skipped — Configure Anytime",
                    accentColor = if (credentialsConfigured) FocusColors.Emerald else FocusColors.Amber,
                )
            }

            Text(
                text = "Your 7-Step Unlock Shield",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Whenever Strict Lock is active and you try to weaken or remove a block, Sentinel will guide you through these 7 steps (and send you a reminder notification now):",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    steps.forEach { (num, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(FocusColors.Indigo.copy(alpha = 0.22f))
                                    .border(1.dp, FocusColors.Indigo.copy(alpha = 0.6f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = num,
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = FocusColors.TextPrimary,
                            )
                        }
                    }
                }
            }

            Text(
                text = "Strict Lock starts OFF so you can grant permissions and add your first apps & websites smoothly before locking in.",
                style = MaterialTheme.typography.labelSmall,
                color = FocusColors.TextMuted,
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GradientButton(
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_finish_button"),
            ) {
                Text("Finish & Enter Sentinel", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
            ) {
                Text("Go Back", color = FocusColors.TextSecondary)
            }
        }
    }
}
