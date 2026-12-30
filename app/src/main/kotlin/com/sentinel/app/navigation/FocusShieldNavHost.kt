package com.sentinel.app.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.di.AppContainer
import com.sentinel.app.ui.apps.AppsScreen
import com.sentinel.app.ui.apps.AppsViewModel
import com.sentinel.app.ui.blocks.BlocksScreen
import com.sentinel.app.ui.blocks.BlocksViewModel
import com.sentinel.app.ui.gauntlet.UnlockGauntletScreen
import com.sentinel.app.ui.onboarding.CredentialsSetupScreen
import com.sentinel.app.ui.onboarding.OnboardingFlowScreen
import com.sentinel.app.ui.shield.ShieldScreen
import com.sentinel.app.ui.shield.ShieldViewModel
import com.sentinel.app.ui.shield.StrictModeWarningDialog
import com.sentinel.app.ui.theme.FocusColors

private enum class FocusTab(val label: String, val icon: ImageVector) {
    SHIELD("Shield", Icons.Default.Shield),
    BLOCKLIST("Blocklist", Icons.Default.Block),
    APPS("Apps", Icons.Default.Apps),
}

private enum class TopDestination {
    LOADING,
    ONBOARDING,
    CREDENTIALS_SETUP,
    GAUNTLET,
    MAIN,
}

private sealed interface PendingGuardedAction {
    val description: String

    data object DisableStrictLock : PendingGuardedAction {
        override val description: String = "Turn off Strict Lock"
    }

    data class IncreaseAppTimer(
        val packageName: String,
        val appName: String,
        val newLimitMinutes: Int,
    ) : PendingGuardedAction {
        override val description: String = "Increase daily timer for $appName to ${newLimitMinutes}m"
    }

    data class DeleteAppTimer(
        val packageName: String,
    ) : PendingGuardedAction {
        override val description: String = "Remove daily app timer"
    }

    data class DisableRewireMode(
        val packageName: String,
        val appName: String,
    ) : PendingGuardedAction {
        override val description: String = "Turn off Rewire Mode for $appName"
    }

    data class DisableRewireDomain(
        val domain: String,
    ) : PendingGuardedAction {
        override val description: String = "Turn off Rewire Mode for $domain"
    }

    data class DeleteBlockedTarget(
        val id: Long,
        val label: String,
    ) : PendingGuardedAction {
        override val description: String = "Remove block rule: $label"
    }

    data class DisableFocusSchedule(
        val schedule: FocusSchedule,
    ) : PendingGuardedAction {
        override val description: String = "Disable ${schedule.name} schedule"
    }

    data object ManageDeviceAdmin : PendingGuardedAction {
        override val description: String = "Turn off Uninstall Guard"
    }

    data class RemoveCustomBrowser(
        val packageName: String,
        val label: String,
    ) : PendingGuardedAction {
        override val description: String = "Remove browser: $label"
    }

    data object DisableBlockUnsupportedBrowsers : PendingGuardedAction {
        override val description: String = "Allow other browsers"
    }

    data object DisableAdultContentBlock : PendingGuardedAction {
        override val description: String = "Turn off adult content blocking"
    }
}

@Composable
fun FocusShieldNavHost(
    container: AppContainer,
    shieldViewModel: ShieldViewModel,
    onOpenUsageAccessSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onOpenDeviceAdminSettings: () -> Unit,
    onOpenNetworkDnsSettings: () -> Unit,
) {
    val shieldState by shieldViewModel.uiState.collectAsStateWithLifecycle()

    if (!shieldState.isSettingsLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(FocusColors.Canvas),
        )
        return
    }

    if (!shieldState.settings.onboardingCompleted) {
        OnboardingFlowScreen(
            onComplete = { password, pattern, recoveryKey, includeSudoku ->
                shieldViewModel.completeOnboarding(
                    masterPassword = password,
                    unlockPattern = pattern,
                    recoveryKey = recoveryKey,
                    includeSudokuInGauntlet = includeSudoku,
                )
            },
        )
        return
    }

    // Defer AppsViewModel and BlocksViewModel until onboarding is done so cold start
    // on loading/onboarding never triggers PackageManager or browser scans.
    val appsFactory = remember(container) {
        AppsViewModel.Factory(
            blocklistRepository = container.blocklistRepository,
            rewireRepository = container.rewireRepository,
            settingsRepository = container.settingsRepository,
            installedAppsProvider = container.installedAppsProvider,
        )
    }
    val blocksFactory = remember(container) {
        BlocksViewModel.Factory(
            appContext = container.appContext,
            blocklistRepository = container.blocklistRepository,
            rewireRepository = container.rewireRepository,
            settingsRepository = container.settingsRepository,
        )
    }
    val appsViewModel: AppsViewModel = viewModel(factory = appsFactory)
    val blocksViewModel: BlocksViewModel = viewModel(factory = blocksFactory)

    val appsState by appsViewModel.uiState.collectAsStateWithLifecycle()
    val blocksState by blocksViewModel.uiState.collectAsStateWithLifecycle()

    // Refresh installed apps & browsers whenever returning to Sentinel (e.g. after Play Store install).
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumedOnce by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (resumedOnce) {
                    appsViewModel.refreshInstalledApps(forceRefresh = true)
                    blocksViewModel.refreshInstalledBrowsers()
                } else {
                    resumedOnce = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var activeTab by rememberSaveable { mutableStateOf(FocusTab.SHIELD) }
    var showFullScreenCredentialsSetup by rememberSaveable { mutableStateOf(false) }
    var isRecoveryCredentialReset by rememberSaveable { mutableStateOf(false) }
    var showPostCredentialsStrictWarning by rememberSaveable { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingGuardedAction?>(null) }

    if (showPostCredentialsStrictWarning) {
        StrictModeWarningDialog(
            onDismiss = { showPostCredentialsStrictWarning = false },
            onConfirmEnable = {
                showPostCredentialsStrictWarning = false
                shieldViewModel.setStrictLockEnabled(true)
            },
        )
    }

    val destination = when {
        !shieldState.isSettingsLoaded -> TopDestination.LOADING
        !shieldState.settings.onboardingCompleted -> TopDestination.ONBOARDING
        showFullScreenCredentialsSetup -> TopDestination.CREDENTIALS_SETUP
        pendingAction != null -> TopDestination.GAUNTLET
        else -> TopDestination.MAIN
    }

    AnimatedContent(
        targetState = destination,
        transitionSpec = {
            when {
                targetState == TopDestination.GAUNTLET || targetState == TopDestination.CREDENTIALS_SETUP -> {
                    (slideInVertically(tween(260)) { it / 6 } + fadeIn(tween(220))) togetherWith
                        fadeOut(tween(180))
                }
                initialState == TopDestination.GAUNTLET || initialState == TopDestination.CREDENTIALS_SETUP -> {
                    fadeIn(tween(220)) togetherWith
                        (slideOutVertically(tween(240)) { it / 6 } + fadeOut(tween(200)))
                }
                else -> fadeIn(tween(240)) togetherWith fadeOut(tween(180))
            }
        },
        label = "root_screen_transition",
    ) { screen ->
        when (screen) {
            TopDestination.LOADING -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(FocusColors.Canvas),
                )
            }

            TopDestination.ONBOARDING -> {
                OnboardingFlowScreen(
                    onComplete = { password, pattern, recoveryKey, includeSudoku ->
                        shieldViewModel.completeOnboarding(
                            masterPassword = password,
                            unlockPattern = pattern,
                            recoveryKey = recoveryKey,
                            includeSudokuInGauntlet = includeSudoku,
                        )
                    },
                )
            }

            TopDestination.CREDENTIALS_SETUP -> {
                CredentialsSetupScreen(
                    isRecoveryReset = isRecoveryCredentialReset,
                    onCancel = {
                        showFullScreenCredentialsSetup = false
                        isRecoveryCredentialReset = false
                    },
                    onCompleted = { password, pattern, recoveryKey ->
                        shieldViewModel.saveCredentials(password, pattern, recoveryKey)
                        val wasRecovery = isRecoveryCredentialReset
                        showFullScreenCredentialsSetup = false
                        isRecoveryCredentialReset = false
                        if (!wasRecovery) {
                            // Always present the Strict Mode commitment warning before activating.
                            showPostCredentialsStrictWarning = true
                        }
                    },
                )
            }

            TopDestination.GAUNTLET -> {
                val activeGuardedAction = pendingAction ?: return@AnimatedContent
                UnlockGauntletScreen(
                    actionDescription = activeGuardedAction.description,
                    verifyPassword = shieldState.settings::verifyPassword,
                    verifyPattern = shieldState.settings::verifyPattern,
                    persistedLockedUntilElapsedMs = shieldState.settings.effectiveGauntletLockoutUntil(),
                    onFailedAttempt = { maxAttempts, lockoutMs ->
                        shieldViewModel.recordGauntletFailedAttempt(maxAttempts, lockoutMs)
                    },
                    onCredentialVerified = shieldViewModel::resetGauntletFailedAttempts,
                    hasRecoveryKeyConfigured = shieldState.settings.hasRecoveryKeyConfigured,
                    recoveryTimer = shieldState.settings.recoveryTimer,
                    verifyRecoveryKey = shieldState.settings::verifyRecoveryKey,
                    onStart24HourRecovery = shieldViewModel::startRecoveryTimer,
                    onRecoveryAuthorized = {
                        pendingAction = null
                        isRecoveryCredentialReset = true
                        showFullScreenCredentialsSetup = true
                    },
                    includeSudokuInGauntlet = shieldState.settings.includeSudokuInGauntlet,
                    motivationNote = shieldState.settings.motivationNote,
                    onCancel = { pendingAction = null },
                    onGauntletPassed = {
                        when (activeGuardedAction) {
                            PendingGuardedAction.DisableStrictLock -> {
                                // Only the explicit "lower the shield" action pauses anti-tamper; other
                                // guarded edits must not hand out a 5-minute uninstall/force-stop window.
                                shieldViewModel.grantTemporaryUnlockWindow()
                                shieldViewModel.setStrictLockEnabled(false)
                            }
                            is PendingGuardedAction.IncreaseAppTimer -> {
                                appsViewModel.saveAppLimit(
                                    packageName = activeGuardedAction.packageName,
                                    appName = activeGuardedAction.appName,
                                    dailyLimitMinutes = activeGuardedAction.newLimitMinutes,
                                )
                            }
                            is PendingGuardedAction.DeleteAppTimer -> {
                                appsViewModel.removeAppLimit(activeGuardedAction.packageName)
                            }
                            is PendingGuardedAction.DisableRewireMode -> {
                                appsViewModel.disableRewireMode(activeGuardedAction.packageName)
                            }
                            is PendingGuardedAction.DisableRewireDomain -> {
                                blocksViewModel.disableRewireForDomain(activeGuardedAction.domain)
                            }
                            is PendingGuardedAction.DeleteBlockedTarget -> {
                                blocksViewModel.deleteTarget(activeGuardedAction.id)
                            }
                            is PendingGuardedAction.DisableFocusSchedule -> {
                                shieldViewModel.updateSchedule(activeGuardedAction.schedule.copy(enabled = false))
                            }
                            PendingGuardedAction.ManageDeviceAdmin -> {
                                shieldViewModel.grantTemporaryUnlockWindow()
                                onOpenDeviceAdminSettings()
                            }
                            is PendingGuardedAction.RemoveCustomBrowser -> {
                                blocksViewModel.removeCustomBrowser(activeGuardedAction.packageName)
                            }
                            PendingGuardedAction.DisableBlockUnsupportedBrowsers -> {
                                blocksViewModel.setBlockUnsupportedBrowsers(false)
                            }
                            PendingGuardedAction.DisableAdultContentBlock -> {
                                blocksViewModel.setAdultContentBlockEnabled(false)
                            }
                        }
                        pendingAction = null
                    },
                )
            }

            TopDestination.MAIN -> {
                Scaffold(
                    containerColor = FocusColors.Canvas,
                    contentWindowInsets = WindowInsets.statusBars,
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (slideInHorizontally(tween(220)) { dir * (it / 10) } + fadeIn(tween(200))) togetherWith
                                    (slideOutHorizontally(tween(180)) { -dir * (it / 12) } + fadeOut(tween(160)))
                            },
                            label = "main_tab_transition",
                        ) { tab ->
                            when (tab) {
                                FocusTab.APPS -> AppsScreen(
                                    uiState = appsState,
                                    activeRewireCount = shieldState.activeRewireCount,
                                    activeRewireMaxPhase = shieldState.activeRewireMaxPhase,
                                    onSearchQueryChange = appsViewModel::updateSearchQuery,
                                    onSaveLimit = { pkg, name, newMins, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.IncreaseAppTimer(pkg, name, newMins)
                                        } else {
                                            appsViewModel.saveAppLimit(pkg, name, newMins)
                                        }
                                    },
                                    onDeleteLimit = { pkg, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DeleteAppTimer(pkg)
                                        } else {
                                            appsViewModel.removeAppLimit(pkg)
                                        }
                                    },
                                    onEnableRewire = { pkg, name ->
                                        appsViewModel.enableRewireMode(pkg, name)
                                    },
                                    onDisableRewire = { pkg, name, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DisableRewireMode(pkg, name)
                                        } else {
                                            appsViewModel.disableRewireMode(pkg)
                                        }
                                    },
                                    loadAppIcon = appsViewModel::loadAppIcon,
                                )

                                FocusTab.BLOCKLIST -> BlocksScreen(
                                    uiState = blocksState,
                                    installedApps = remember(appsState.apps) {
                                        appsState.apps.map { it.app.packageName to it.app.appName }
                                    },
                                    onAddUninstalledApp = blocksViewModel::addUninstalledApp,
                                    onAddPopularAppsBatch = blocksViewModel::addUninstalledAppsBatch,
                                    onAddWebsite = blocksViewModel::addWebsite,
                                    onClearFeedback = blocksViewModel::clearFeedback,
                                    onRequestDeleteTarget = { target, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DeleteBlockedTarget(target.id, target.value)
                                        } else {
                                            blocksViewModel.deleteTarget(target.id)
                                        }
                                    },
                                    onAddCustomBrowser = blocksViewModel::addCustomBrowser,
                                    onRequestRemoveCustomBrowser = { pkg, label, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.RemoveCustomBrowser(pkg, label)
                                        } else {
                                            blocksViewModel.removeCustomBrowser(pkg)
                                        }
                                    },
                                    onToggleBlockUnsupportedBrowsers = { enable, requiresGauntlet ->
                                        if (!enable && requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DisableBlockUnsupportedBrowsers
                                        } else {
                                            blocksViewModel.setBlockUnsupportedBrowsers(enable)
                                        }
                                    },
                                    onToggleAdultContentBlock = { enable, requiresGauntlet ->
                                        if (!enable && requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DisableAdultContentBlock
                                        } else {
                                            blocksViewModel.setAdultContentBlockEnabled(enable)
                                        }
                                    },
                                    onToggleRewireDomain = { domain, enable, requiresGauntlet ->
                                        if (!enable && requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DisableRewireDomain(domain)
                                        } else if (enable) {
                                            blocksViewModel.enableRewireForDomain(domain)
                                        } else {
                                            blocksViewModel.disableRewireForDomain(domain)
                                        }
                                    },
                                )

                                FocusTab.SHIELD -> ShieldScreen(
                                    uiState = shieldState,
                                    onEnableStrictLock = { shieldViewModel.setStrictLockEnabled(true) },
                                    onRequestDisableStrictLock = {
                                        pendingAction = PendingGuardedAction.DisableStrictLock
                                    },
                                    onOpenFullScreenCredentialsSetup = { showFullScreenCredentialsSetup = true },
                                    onToggleSchedule = { schedule, enable, requiresGauntlet ->
                                        if (requiresGauntlet) {
                                            pendingAction = PendingGuardedAction.DisableFocusSchedule(schedule)
                                        } else {
                                            shieldViewModel.updateSchedule(schedule.copy(enabled = enable))
                                        }
                                    },
                                    onUpdateScheduleHours = shieldViewModel::updateSchedule,
                                    onSaveMotivationNote = shieldViewModel::saveMotivationNote,
                                    onOpenUsageAccessSettings = onOpenUsageAccessSettings,
                                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                    onToggleVpn = onToggleVpn,
                                    onOpenDeviceAdminSettings = {
                                        val needsGauntlet = shieldState.permissions.deviceAdminGranted &&
                                            shieldState.settings.hasCredentialsConfigured &&
                                            !shieldState.settings.isInTemporaryUnlockWindow()
                                        if (needsGauntlet) {
                                            pendingAction = PendingGuardedAction.ManageDeviceAdmin
                                        } else {
                                            onOpenDeviceAdminSettings()
                                        }
                                    },
                                    onOpenNetworkDnsSettings = onOpenNetworkDnsSettings,
                                    onTogglePublicDnsFallback = shieldViewModel::setAllowPublicDnsFallback,
                                    onStartStorageRecoveryTimer = shieldViewModel::startRecoveryTimer,
                                    onCompleteStorageRecoveryReset = {
                                        isRecoveryCredentialReset = true
                                        showFullScreenCredentialsSetup = true
                                    },
                                    onClearRecentBlocks = shieldViewModel::clearRecentBlockDetails,
                                    onSelectThemeMode = shieldViewModel::setThemeMode,
                                )
                            }
                        }

                        FloatingBottomBar(
                            activeTab = activeTab,
                            onSelectTab = { activeTab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingBottomBar(
    activeTab: FocusTab,
    onSelectTab: (FocusTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barShape = remember { RoundedCornerShape(20.dp) }
    val isDark = FocusColors.isDark
    val hairline = FocusColors.HairlineBorder
    val rimBrush = remember(isDark, hairline) {
        Brush.verticalGradient(
            colors = listOf(
                if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
                hairline,
            ),
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(FocusColors.SurfaceCard.copy(alpha = 0.96f))
            .border(1.dp, rimBrush, barShape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FocusTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val bg by animateColorAsState(
                targetValue = if (selected) FocusColors.Indigo.copy(alpha = 0.22f) else Color.Transparent,
                animationSpec = tween(200),
                label = "tab_bg_${tab.name}",
            )
            val tint by animateColorAsState(
                targetValue = if (selected) FocusColors.Indigo else FocusColors.TextSecondary,
                animationSpec = tween(200),
                label = "tab_tint_${tab.name}",
            )
            val labelColor by animateColorAsState(
                targetValue = if (selected) FocusColors.TextPrimary else FocusColors.TextSecondary,
                animationSpec = tween(200),
                label = "tab_label_${tab.name}",
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .semantics { this.selected = selected }
                    .clickable(role = Role.Tab) { onSelectTab(tab) }
                    .padding(vertical = 8.dp)
                    .testTag("tab_${tab.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(imageVector = tab.icon, contentDescription = null, tint = tint)
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
