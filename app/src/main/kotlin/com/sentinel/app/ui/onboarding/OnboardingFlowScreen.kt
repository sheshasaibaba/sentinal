package com.sentinel.app.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import com.sentinel.app.R
import com.sentinel.app.core.data.security.RecoveryKeyGenerator
import com.sentinel.app.ui.gauntlet.PatternLockCanvas
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle
import com.sentinel.app.util.MotivationNotifier
import com.sentinel.app.util.findActivity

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
    onComplete: (
        masterPassword: String?,
        unlockPattern: List<Int>?,
        recoveryKey: String?,
        includeSudokuInGauntlet: Boolean,
    ) -> Unit,
) {
    val context = LocalContext.current
    // Preserve non-secret navigation state across rotation; keep credentials and recovery key memory-only.
    var page by rememberSaveable { mutableIntStateOf(1) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var confirmedPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    val recoveryKey = remember { RecoveryKeyGenerator.generate() }
    var skippedCredentials by rememberSaveable { mutableStateOf(false) }
    var includeSudokuChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val isSensitivePage = page in 3..5
    DisposableEffect(context, isSensitivePage) {
        val window = context.findActivity()?.window
        if (isSensitivePage) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (isSensitivePage) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    val finishOnboarding: () -> Unit = {
        MotivationNotifier.sendOnboardingBriefing(context)
        val includeSudoku = includeSudokuChoice == true
        if (skippedCredentials || password.length < 4 || confirmedPattern.size < 4) {
            onComplete(null, null, null, includeSudoku)
        } else {
            onComplete(password, confirmedPattern, recoveryKey, includeSudoku)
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
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            // Top 7-step minimalist progress bar
            OnboardingStepBar(currentStep = page, totalSteps = 7)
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
                        finishLabel = "I saved my recovery code",
                        onBack = { page = 4 },
                        onFinish = { page = 6 },
                    )
                    6 -> SudokuChoicePage(
                        selectedIncludeSudoku = includeSudokuChoice,
                        onSelect = { includeSudokuChoice = it },
                        onBack = { page = if (skippedCredentials) 2 else 5 },
                        onNext = { page = 7 },
                    )
                    7 -> UnlockBriefingPage(
                        credentialsConfigured = !skippedCredentials && password.length >= 4 && confirmedPattern.size >= 4,
                        onBack = { page = 6 },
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
                text = "Take back your focus",
                style = MaterialTheme.typography.headlineLarge,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "Sentinel blocks distracting apps and websites on your phone, and adds real steps before you can turn your blocks off. It works completely offline with no internet required and never sends your data anywhere.",
                style = MaterialTheme.typography.bodyLarge,
                color = FocusColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(text = "Works offline", accentColor = FocusColors.Emerald)
                StatusPill(text = "Zero data sent", accentColor = FocusColors.Indigo)
                StatusPill(text = "No VPN needed", accentColor = FocusColors.Violet)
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
                text = "Why Sentinel asks for each permission",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Sentinel works completely offline without internet, has no servers or accounts, and never sends your data anywhere. These permissions stay strictly on your phone so you can grant them with peace of mind.",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            Spacer(modifier = Modifier.height(4.dp))

            FeatureReasonCard(
                icon = Icons.Default.Timer,
                title = "App timers (Usage Access)",
                purpose = "Checks how long you use each app today and blocks it when your time runs out.",
            )
            FeatureReasonCard(
                icon = Icons.Default.PrivacyTip,
                title = "App, browser & Settings guard (Accessibility)",
                purpose = "Blocks distracting apps when you open them, blocks websites in your browsers, and keeps you from turning off Sentinel in Settings while locked.",
            )
            FeatureReasonCard(
                icon = Icons.Default.AdminPanelSettings,
                title = "Uninstall protection (Device Admin)",
                purpose = "Adds an extra step before Sentinel can be uninstalled while Strict Lock is on. Everything stays on your phone.",
            )
            FeatureReasonCard(
                icon = Icons.Default.VpnLock,
                title = "Extra website blocker (optional)",
                purpose = "Optional blocker for other browsers and apps. Leave it off if you use ProtonVPN or another VPN.",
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
                Text("Got it, continue", fontWeight = FontWeight.SemiBold)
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

@OptIn(ExperimentalLayoutApi::class)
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
    val isImeVisible = WindowInsets.isImeVisible
    val scrollState = rememberScrollState()
    val confirmFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    val submitPassword: () -> Unit = {
        when {
            password.length < 4 -> errorMessage = "Password must be at least 4 characters."
            password != confirmPassword -> errorMessage = "Passwords do not match."
            else -> onNext()
        }
    }

    LaunchedEffect(errorMessage, passwordsMatch) {
        if (errorMessage != null || passwordsMatch) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 10.dp else 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!isImeVisible) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = FocusColors.Indigo,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Text(
                        text = "Create a master password",
                        style = if (isImeVisible) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (showSkip) {
                    TextButton(
                        onClick = onSkip,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("onboarding_skip_password"),
                    ) {
                        Text("Set up later", color = FocusColors.TextSecondary)
                    }
                }
            }

            AnimatedVisibility(visible = !isImeVisible) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "You will enter this first whenever you want to change or turn off your blocks.",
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
                            text = "Heads up: if you forget your password or pattern later, you will need your 16-character recovery code (shown next) or you will have to wait 24 hours to reset it.",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextPrimary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = password,
                onValueChange = {
                    onPasswordChange(it)
                    errorMessage = null
                },
                label = { Text("Master Password (min 4 chars)", color = FocusColors.TextSecondary) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { confirmFocusRequester.requestFocus() },
                ),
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
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { submitPassword() },
                ),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(confirmFocusRequester)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            scope.launch { scrollState.animateScrollTo(scrollState.maxValue) }
                        }
                    }
                    .testTag("setup_confirm_password_input"),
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.height(50.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FocusColors.HairlineBorder),
            ) {
                if (backLabel != null && !isImeVisible) {
                    Text(backLabel, color = FocusColors.TextSecondary)
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = backLabel ?: "Go Back",
                        tint = FocusColors.TextPrimary,
                    )
                }
            }
            GradientButton(
                onClick = submitPassword,
                modifier = Modifier
                    .weight(1f)
                    .testTag("setup_password_next"),
            ) {
                Text("Continue to 3×3 Pattern", fontWeight = FontWeight.SemiBold)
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
                    patternStage == 2 && isConfirmed -> "Pattern saved"
                    patternStage == 2 -> "Confirm your pattern"
                    else -> "Set your 3×3 pattern"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = if (patternStage == 1) {
                    "Connect at least 4 dots. You can clear and redraw before moving on."
                } else {
                    "Draw the same pattern one more time to confirm, or go back to change it."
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
                    Text("Next: confirm pattern", fontWeight = FontWeight.SemiBold)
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
private fun SudokuChoicePage(
    selectedIncludeSudoku: Boolean?,
    onSelect: (Boolean) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StatusPill(text = "Quick game preference", accentColor = FocusColors.Indigo)

            Text(
                text = "Do you know how to play Sudoku?",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "The unlock challenge includes short puzzle games. Sudoku can be hard if you have not played it before, so you can choose whether to include it.",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            Spacer(modifier = Modifier.height(6.dp))

            SudokuOptionCard(
                title = "Yes, include Sudoku",
                subtitle = "I know how Sudoku works and want it in my unlock games.",
                selected = selectedIncludeSudoku == true,
                onClick = { onSelect(true) },
            )

            SudokuOptionCard(
                title = "No, skip Sudoku",
                subtitle = "Leave Sudoku out and use the other puzzle games instead.",
                selected = selectedIncludeSudoku == false,
                onClick = { onSelect(false) },
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GradientButton(
                onClick = onNext,
                enabled = selectedIncludeSudoku != null,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_sudoku_next"),
            ) {
                Text("Continue", fontWeight = FontWeight.SemiBold)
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

@Composable
private fun SudokuOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (selected) FocusColors.Indigo else FocusColors.HairlineBorder,
        contentPadding = PaddingValues(16.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (selected) FocusColors.Emerald else FocusColors.HairlineBorder,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun UnlockBriefingPage(
    credentialsConfigured: Boolean,
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    val highlights = listOf(
        "1" to "Your master password and 3×3 pattern",
        "2" to "Short puzzle games in between so you pause and think",
        "3" to "A quick look at your reminder note and a final check",
    )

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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = FocusColors.Amber)
                StatusPill(
                    text = if (credentialsConfigured) "Password & pattern saved" else "Skipped for now (set up anytime)",
                    accentColor = if (credentialsConfigured) FocusColors.Emerald else FocusColors.Amber,
                )
            }

            Text(
                text = "9 steps to unlock",
                style = MaterialTheme.typography.headlineSmall,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "When Strict Lock is on, changing or turning off a block takes 9 short steps. It is not hard, just enough to stop you from unlocking on autopilot.",
                style = MaterialTheme.typography.bodySmall,
                color = FocusColors.TextSecondary,
            )

            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    highlights.forEach { (num, label) ->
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
                text = "Strict Lock starts off so you can turn on permissions and add your apps and websites first.",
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
                Text("Start using Sentinel", fontWeight = FontWeight.SemiBold)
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
