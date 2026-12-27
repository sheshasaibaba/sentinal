package com.sentinel.app.ui.shield

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sentinel.app.R
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.ThemeMode
import com.sentinel.app.core.data.schedule.FocusScheduleEvaluator
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientProgressBar
import com.sentinel.app.ui.theme.SectionHeader
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle

@Composable
fun ShieldScreen(
    uiState: ShieldUiState,
    onEnableStrictLock: () -> Unit,
    onRequestDisableStrictLock: () -> Unit,
    onOpenFullScreenCredentialsSetup: () -> Unit,
    onToggleSchedule: (schedule: FocusSchedule, enable: Boolean, requiresGauntlet: Boolean) -> Unit,
    onUpdateScheduleHours: (schedule: FocusSchedule) -> Unit,
    onSaveMotivationNote: (String) -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onOpenDeviceAdminSettings: () -> Unit,
    onOpenNetworkDnsSettings: () -> Unit,
    onTogglePublicDnsFallback: (Boolean) -> Unit = {},
    onStartStorageRecoveryTimer: () -> Unit = {},
    onCompleteStorageRecoveryReset: () -> Unit = {},
    onClearRecentBlocks: () -> Unit = {},
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var editingNote by remember { mutableStateOf(false) }
    var showStrictWarning by remember { mutableStateOf(false) }
    var showMissingPermissionsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showClearRecentDialog by remember { mutableStateOf(false) }
    var pendingScheduleEnable by remember { mutableStateOf<FocusSchedule?>(null) }
    var showDeviceAdminGauntletConfirm by remember { mutableStateOf(false) }
    var schedulesExpanded by rememberSaveable { mutableStateOf(false) }
    var permissionsExpanded by rememberSaveable { mutableStateOf(false) }
    var recentBlocksExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(schedulesExpanded) {
        if (schedulesExpanded) {
            kotlinx.coroutines.delay(80L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "schedules" }?.index
            if (idx != null) listState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(permissionsExpanded) {
        if (permissionsExpanded) {
            kotlinx.coroutines.delay(80L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "permissions" }?.index
            if (idx != null) listState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(recentBlocksExpanded) {
        if (recentBlocksExpanded) {
            kotlinx.coroutines.delay(80L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "recent_blocks" }?.index
            if (idx != null) listState.animateScrollToItem(idx)
        }
    }
    var editingSchedule by remember { mutableStateOf<FocusSchedule?>(null) }
    var noteDraft by remember(uiState.settings.motivationNote) {
        mutableStateOf(uiState.settings.motivationNote)
    }

    val context = LocalContext.current
    val appVersionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.3.0" }
    }

    // Refresh status badges only when a temp unlock expires or at the next minute boundary
    // when a schedule is enabled, avoiding periodic 15-second full-screen recompositions.
    var liveTick by remember { mutableLongStateOf(0L) }
    val tempUnlockUntil = uiState.settings.temporaryUnlockUntilElapsedMs
    val hasEnabledSchedule = uiState.settings.schedules.any { it.enabled }
    LaunchedEffect(tempUnlockUntil, hasEnabledSchedule) {
        while (true) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val tempRemainingMs = if (tempUnlockUntil > nowElapsed) tempUnlockUntil - nowElapsed else null
            val nextDelayMs = when {
                tempRemainingMs != null -> (tempRemainingMs + 250L).coerceAtMost(60_000L)
                hasEnabledSchedule -> {
                    val nowEpoch = System.currentTimeMillis()
                    (60_000L - (nowEpoch % 60_000L)) + 250L
                }
                else -> break
            }
            kotlinx.coroutines.delay(nextDelayMs)
            liveTick += 1L
        }
    }
    @Suppress("UNUSED_VARIABLE")
    val tickRead = liveTick

    val isManualLocked = uiState.settings.isStrictLockEnabled
    val isScheduleActive = uiState.activeScheduleName != null || uiState.settings.isScheduleLockActive()
    val isEffectivelyLocked = isManualLocked || isScheduleActive
    val inTempUnlock = uiState.settings.isInTemporaryUnlockWindow()
    val allCorePermissionsGranted = uiState.permissions.usageAccessGranted &&
        uiState.permissions.accessibilityGranted &&
        uiState.permissions.deviceAdminGranted
    val shieldActive = isEffectivelyLocked ||
        uiState.permissions.accessibilityGranted ||
        uiState.permissions.vpnRunning

    if (showStrictWarning) {
        StrictModeWarningDialog(
            onDismiss = { showStrictWarning = false },
            onConfirmEnable = {
                showStrictWarning = false
                onEnableStrictLock()
            },
        )
    }

    if (showMissingPermissionsDialog) {
        MissingPermissionsRequiredDialog(
            usageAccessGranted = uiState.permissions.usageAccessGranted,
            accessibilityGranted = uiState.permissions.accessibilityGranted,
            deviceAdminGranted = uiState.permissions.deviceAdminGranted,
            onOpenUsageAccess = {
                showMissingPermissionsDialog = false
                onOpenUsageAccessSettings()
            },
            onOpenAccessibility = {
                showMissingPermissionsDialog = false
                onOpenAccessibilitySettings()
            },
            onOpenDeviceAdmin = {
                showMissingPermissionsDialog = false
                onOpenDeviceAdminSettings()
            },
            onDismiss = { showMissingPermissionsDialog = false },
        )
    }

    if (showAboutDialog) {
        AboutSentinelDialog(onDismiss = { showAboutDialog = false })
    }

    if (showClearRecentDialog) {
        AlertDialog(
            onDismissRequest = { showClearRecentDialog = false },
            containerColor = FocusColors.SurfaceCard,
            title = {
                Text(
                    text = "Clear recent block details?",
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "This removes site and app names from Recent local blocks and Most-Resisted This Week. Your daily and 7-day block counts stay intact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearRecentDialog = false
                        recentBlocksExpanded = false
                        onClearRecentBlocks()
                    },
                ) {
                    Text("Clear details", color = FocusColors.Rose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearRecentDialog = false }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }

    editingSchedule?.let { schedule ->
        ScheduleTimeEditorDialog(
            schedule = schedule,
            onDismiss = { editingSchedule = null },
            onSave = { updated ->
                editingSchedule = null
                onUpdateScheduleHours(updated)
            },
        )
    }

    pendingScheduleEnable?.let { schedule ->
        AlertDialog(
            onDismissRequest = { pendingScheduleEnable = null },
            containerColor = FocusColors.SurfaceCard,
            title = {
                Text(
                    text = "Turn on ${schedule.name}?",
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "This turns Strict Lock on automatically during ${FocusScheduleEvaluator.formatWindow(schedule)}. Turning it off while locked requires the Unlock Gauntlet. Are you sure?",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingScheduleEnable = null
                        onToggleSchedule(schedule, true, false)
                    },
                ) {
                    Text("Turn on", color = FocusColors.Emerald, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingScheduleEnable = null }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }

    if (showDeviceAdminGauntletConfirm) {
        AlertDialog(
            onDismissRequest = { showDeviceAdminGauntletConfirm = false },
            containerColor = FocusColors.SurfaceCard,
            title = {
                Text(
                    text = "Turn on Uninstall Guard?",
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "Uninstall Guard (Device Admin) keeps Sentinel from being removed on impulse. Once turned on, turning it off later requires the Unlock Gauntlet. Continue?",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeviceAdminGauntletConfirm = false
                        onOpenDeviceAdminSettings()
                    },
                ) {
                    Text("Continue", color = FocusColors.Indigo, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeviceAdminGauntletConfirm = false }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(FocusColors.Canvas)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Dedicated Storage Recovery Mode Card (shown when DataStore corruption / IOException triggered fail-closed mode)
        if (uiState.settings.storageRecoveryRequired) {
            item {
                StorageRecoveryModeCard(
                    recoveryTimer = uiState.settings.recoveryTimer,
                    onStart24HourRecovery = onStartStorageRecoveryTimer,
                    onCompleteRecoveryReset = onCompleteStorageRecoveryReset,
                )
            }
        }

        // Hero Status Card
        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (isEffectivelyLocked) FocusColors.Emerald.copy(alpha = 0.55f) else FocusColors.Indigo.copy(alpha = 0.45f),
                contentPadding = PaddingValues(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF0A0B0D))
                                .border(
                                    width = 1.dp,
                                    color = if (shieldActive) FocusColors.Emerald.copy(alpha = 0.7f) else FocusColors.Indigo.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(14.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.sentinel_emblem),
                                contentDescription = "Sentinel logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Sentinel",
                                style = MaterialTheme.typography.titleLarge,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            StatusPill(
                                text = when {
                                    isEffectivelyLocked && inTempUnlock -> "5m UNLOCKED"
                                    isManualLocked -> "STRICT LOCK ON"
                                    uiState.activeScheduleName != null -> "${uiState.activeScheduleName.uppercase()} ON"
                                    else -> "PAUSED"
                                },
                                accentColor = when {
                                    isEffectivelyLocked && inTempUnlock -> FocusColors.Amber
                                    isEffectivelyLocked -> FocusColors.Emerald
                                    else -> FocusColors.Amber
                                },
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = uiState.todayBlockCount.toString(),
                            style = MaterialTheme.typography.headlineMedium.merge(TabularNumStyle),
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Blocked today",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FocusColors.SurfaceElevated)
                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Strict Lock",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (isManualLocked) {
                                if (uiState.permissions.isDeviceOwner) {
                                    "Strict Lock is on. Full uninstall lock is active."
                                } else {
                                    "Strict Lock is on. Your apps, websites, and Sentinel settings are locked."
                                }
                            } else if (!uiState.settings.hasCredentialsConfigured) {
                                "Blocking is paused. Tap to set your password and pattern."
                            } else {
                                "Blocking is paused. Turn on to block your apps, sites, and Settings."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = isManualLocked,
                        onCheckedChange = { targetEnabled ->
                            if (targetEnabled) {
                                when {
                                    !allCorePermissionsGranted -> showMissingPermissionsDialog = true
                                    uiState.settings.hasCredentialsConfigured -> showStrictWarning = true
                                    else -> onOpenFullScreenCredentialsSetup()
                                }
                            } else {
                                onRequestDisableStrictLock()
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = FocusColors.Indigo,
                            uncheckedThumbColor = FocusColors.TextSecondary,
                            uncheckedTrackColor = FocusColors.HairlineBorder,
                        ),
                        modifier = Modifier.testTag("strict_lock_switch"),
                    )
                }
            }
        }

        // Uninstall Protection Incomplete Warning (if Strict Lock is ON but Device Admin or Accessibility is OFF)
        if (isEffectivelyLocked && (!uiState.permissions.deviceAdminGranted || !uiState.permissions.accessibilityGranted)) {
            item {
                ShadcnCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = FocusColors.Rose.copy(alpha = 0.7f),
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = FocusColors.Rose,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Uninstall Protection Incomplete",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = FocusColors.Rose,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Turn on both Device Admin and Accessibility so Sentinel can guard your settings while Strict Lock is on.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextSecondary,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!uiState.permissions.deviceAdminGranted) {
                                OutlinedButton(
                                    onClick = onOpenDeviceAdminSettings,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, FocusColors.Rose.copy(alpha = 0.65f)),
                                ) {
                                    Text(
                                        text = "Enable Device Admin",
                                        color = FocusColors.Rose,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (!uiState.permissions.accessibilityGranted) {
                                OutlinedButton(
                                    onClick = onOpenAccessibilitySettings,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, FocusColors.Rose.copy(alpha = 0.65f)),
                                ) {
                                    Text(
                                        text = "Enable Accessibility",
                                        color = FocusColors.Rose,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Private DNS (DoH / DoT) Bypass Warning Card (only relevant when Optional DNS VPN is active)
        if (uiState.permissions.vpnRunning && uiState.permissions.privateDnsBypassActive) {
            item {
                ShadcnCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = FocusColors.Amber.copy(alpha = 0.65f),
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Dns,
                                contentDescription = null,
                                tint = FocusColors.Amber,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Phone DNS setting is bypassing your extra blocker",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = FocusColors.Amber,
                                    fontWeight = FontWeight.Bold,
                                )
                                val hostSuffix = uiState.permissions.privateDnsServerHost?.let { " ($it)" }.orEmpty()
                                Text(
                                    text = "Your phone's Private DNS$hostSuffix skips around the extra website blocker. Regular browser blocking still works, or you can turn Private DNS off in Settings.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextSecondary,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenNetworkDnsSettings,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, FocusColors.Amber.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = "Open Network Settings",
                                color = FocusColors.Amber,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // Permissions & Setup (directly below Strict Lock so setup is effortless; compact once 3/3 ready)
        item(key = "permissions") {
            val coreGrantedCount = listOf(
                uiState.permissions.usageAccessGranted,
                uiState.permissions.accessibilityGranted,
                uiState.permissions.deviceAdminGranted || uiState.permissions.isDeviceOwner,
            ).count { it }
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (allCorePermissionsGranted) FocusColors.HairlineBorder else FocusColors.Amber.copy(alpha = 0.55f),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { permissionsExpanded = !permissionsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Permissions & Setup",
                                style = MaterialTheme.typography.titleSmall,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Required phone permissions and optional extra website blocker",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                text = if (allCorePermissionsGranted) "3/3 Ready" else "$coreGrantedCount/3 Setup",
                                accentColor = if (allCorePermissionsGranted) FocusColors.Emerald else FocusColors.Amber,
                            )
                            Icon(
                                imageVector = if (permissionsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (permissionsExpanded) "Collapse permissions" else "Expand permissions",
                                tint = FocusColors.TextSecondary,
                            )
                        }
                    }

                    AnimatedVisibility(visible = permissionsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PermissionChecklistCard(
                                icon = Icons.Default.QueryStats,
                                title = "Usage Access",
                                subtitle = "Tracks daily app usage timers accurately",
                                isGranted = uiState.permissions.usageAccessGranted,
                                grantedLabel = "Granted",
                                missingLabel = "Required",
                                onClick = onOpenUsageAccessSettings,
                            )

                            PermissionChecklistCard(
                                icon = Icons.Default.AccessibilityNew,
                                title = "App & Browser Guard",
                                subtitle = "Blocks chosen apps, websites in browsers, and accidental settings changes",
                                isGranted = uiState.permissions.accessibilityGranted,
                                grantedLabel = "Active",
                                missingLabel = "Required",
                                onClick = onOpenAccessibilitySettings,
                            )

                            PermissionChecklistCard(
                                icon = Icons.Default.AdminPanelSettings,
                                title = if (uiState.permissions.isDeviceOwner) {
                                    "Full Uninstall Lock"
                                } else {
                                    "Uninstall Guard"
                                },
                                subtitle = if (uiState.permissions.isDeviceOwner) {
                                    "Locks uninstall at the system level while Strict Lock is on"
                                } else {
                                    "Makes Sentinel harder to uninstall on impulse and alerts you if it gets turned off"
                                },
                                isGranted = uiState.permissions.deviceAdminGranted || uiState.permissions.isDeviceOwner,
                                grantedLabel = if (uiState.permissions.isDeviceOwner) "Owner" else "Active",
                                missingLabel = "Required",
                                onClick = {
                                    if (!uiState.permissions.deviceAdminGranted && !uiState.permissions.isDeviceOwner) {
                                        showDeviceAdminGauntletConfirm = true
                                    } else {
                                        onOpenDeviceAdminSettings()
                                    }
                                },
                            )

                            PermissionChecklistCard(
                                icon = Icons.Default.VpnLock,
                                title = "Extra website blocker (optional)",
                                subtitle = "Blocks websites in other browsers and apps on your phone. Leave it off if you use ProtonVPN or another VPN.",
                                isGranted = uiState.permissions.vpnRunning,
                                grantedLabel = "Active",
                                missingLabel = "Optional",
                                missingAccentColor = FocusColors.TextSecondary,
                                onClick = { onToggleVpn(!uiState.permissions.vpnRunning) },
                            )

                            ShadcnCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Dns,
                                                contentDescription = null,
                                                tint = if (uiState.settings.allowPublicDnsFallback) FocusColors.Amber else FocusColors.Indigo,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = "Backup Internet Lookup (optional)",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = FocusColors.TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        Text(
                                            text = "Off by default so Sentinel uses your normal Wi-Fi or mobile connection. Turn this on only if pages stop loading while the extra website blocker is on.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = FocusColors.TextSecondary,
                                        )
                                    }
                                    Switch(
                                        checked = uiState.settings.allowPublicDnsFallback,
                                        onCheckedChange = onTogglePublicDnsFallback,
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = FocusColors.Amber,
                                            uncheckedThumbColor = FocusColors.TextSecondary,
                                            uncheckedTrackColor = FocusColors.HairlineBorder,
                                        ),
                                        modifier = Modifier.testTag("public_dns_fallback_switch"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scheduled Focus Profiles (grouped right next to Strict Lock & Permissions)
        item(key = "schedules") {
            val enabledScheduleCount = uiState.settings.schedules.count { it.enabled }
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { schedulesExpanded = !schedulesExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Focus Schedules",
                                style = MaterialTheme.typography.titleSmall,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Turn on Strict Lock automatically during work or sleep hours",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                text = when {
                                    uiState.activeScheduleName != null -> "LIVE"
                                    enabledScheduleCount > 0 -> "$enabledScheduleCount active"
                                    else -> "Off"
                                },
                                accentColor = when {
                                    uiState.activeScheduleName != null -> FocusColors.Emerald
                                    enabledScheduleCount > 0 -> FocusColors.Indigo
                                    else -> FocusColors.TextMuted
                                },
                            )
                            Icon(
                                imageVector = if (schedulesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (schedulesExpanded) "Collapse schedules" else "Expand schedules",
                                tint = FocusColors.TextSecondary,
                            )
                        }
                    }

                    AnimatedVisibility(visible = schedulesExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (schedule in uiState.settings.schedules) {
                                val isNowActive = uiState.activeScheduleName == schedule.name
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(FocusColors.SurfaceElevated)
                                        .border(
                                            1.dp,
                                            if (isNowActive) FocusColors.Emerald.copy(alpha = 0.55f) else FocusColors.HairlineBorder,
                                            RoundedCornerShape(12.dp),
                                        )
                                        .clickable {
                                            if (!isEffectivelyLocked) {
                                                editingSchedule = schedule
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = if (isNowActive) FocusColors.Emerald else if (schedule.enabled) FocusColors.Indigo else FocusColors.TextMuted,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = schedule.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = FocusColors.TextPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                if (isNowActive) {
                                                    StatusPill(text = "LIVE", accentColor = FocusColors.Emerald)
                                                }
                                            }
                                            Text(
                                                text = "${FocusScheduleEvaluator.formatWindow(schedule)} • ${FocusScheduleEvaluator.formatDays(schedule.daysOfWeek)}" +
                                                    if (!isEffectivelyLocked) " (tap to edit)" else "",
                                                style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                                                color = FocusColors.TextSecondary,
                                            )
                                        }
                                    }

                                    Switch(
                                        checked = schedule.enabled,
                                        onCheckedChange = { targetEnabled ->
                                            if (targetEnabled) {
                                                if (!uiState.settings.hasCredentialsConfigured) {
                                                    onOpenFullScreenCredentialsSetup()
                                                } else {
                                                    pendingScheduleEnable = schedule
                                                }
                                            } else {
                                                onToggleSchedule(schedule, false, isEffectivelyLocked)
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = FocusColors.Emerald,
                                            uncheckedThumbColor = FocusColors.TextSecondary,
                                            uncheckedTrackColor = FocusColors.HairlineBorder,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Focus Streak & 7-Day Impulse Insights Card
        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        (if (uiState.focusStreakDays > 0) FocusColors.Emerald else FocusColors.SurfaceElevated)
                                            .copy(alpha = if (uiState.focusStreakDays > 0) 0.18f else 1f),
                                    )
                                    .border(
                                        1.dp,
                                        if (uiState.focusStreakDays > 0) FocusColors.Emerald.copy(alpha = 0.5f) else FocusColors.HairlineBorder,
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = if (uiState.focusStreakDays > 0) FocusColors.Emerald else FocusColors.TextMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = if (uiState.focusStreakDays > 0) {
                                        "${uiState.focusStreakDays}-Day Focus Streak"
                                    } else {
                                        "Start Your Focus Streak"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${uiState.weeklyBlockCount} impulses resisted in the last 7 days",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextSecondary,
                                )
                            }
                        }
                        if (uiState.focusStreakDays > 0) {
                            StatusPill(text = "DAY ${uiState.focusStreakDays}", accentColor = FocusColors.Emerald)
                        }
                    }

                    val categoryMax = maxOf(uiState.weeklyWebsiteBlockCount, uiState.weeklyAppBlockCount, 1)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FocusColors.SurfaceElevated)
                            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Websites",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${uiState.weeklyWebsiteBlockCount} blocked",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                                    color = FocusColors.Rose,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            GradientProgressBar(
                                progress = if (uiState.weeklyWebsiteBlockCount > 0) {
                                    uiState.weeklyWebsiteBlockCount.toFloat() / categoryMax.toFloat()
                                } else {
                                    0f
                                },
                                height = 5.dp,
                                brush = Brush.horizontalGradient(listOf(FocusColors.Rose, FocusColors.Amber)),
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Apps",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${uiState.weeklyAppBlockCount} blocked",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                                    color = FocusColors.Indigo,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            GradientProgressBar(
                                progress = if (uiState.weeklyAppBlockCount > 0) {
                                    uiState.weeklyAppBlockCount.toFloat() / categoryMax.toFloat()
                                } else {
                                    0f
                                },
                                height = 5.dp,
                                brush = Brush.horizontalGradient(listOf(FocusColors.Indigo, FocusColors.Emerald)),
                            )
                        }
                    }
                }
            }
        }

        // Editable Purpose & Motivation Note Card (always editable without the gauntlet)
        item {
            ShadcnCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Purpose & Motivation Note",
                        style = MaterialTheme.typography.titleSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!editingNote) {
                        IconButton(onClick = { editingNote = true }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit note",
                                tint = FocusColors.Indigo,
                            )
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = {
                                    noteDraft = uiState.settings.motivationNote
                                    editingNote = false
                                },
                            ) {
                                Text(
                                    text = "Cancel",
                                    color = FocusColors.TextSecondary,
                                )
                            }
                            TextButton(
                                onClick = {
                                    editingNote = false
                                    onSaveMotivationNote(noteDraft)
                                },
                            ) {
                                Text(
                                    text = "Save",
                                    color = FocusColors.Emerald,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                if (editingNote) {
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        minLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = FocusColors.Indigo,
                            unfocusedBorderColor = FocusColors.HairlineBorder,
                            focusedTextColor = FocusColors.TextPrimary,
                            unfocusedTextColor = FocusColors.TextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "“${uiState.settings.motivationNote}”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = FocusColors.TextSecondary,
                    )
                }
            }
        }

        // Appearance (Light / Dark / System theme selector)
        item(key = "appearance") {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Choose Dark, Light, or match your phone theme",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val options = listOf(
                            ThemeMode.DARK to "Dark",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.SYSTEM to "System",
                        )
                        for ((mode, label) in options) {
                            val selected = uiState.settings.themeMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) FocusColors.Indigo.copy(alpha = 0.2f) else FocusColors.SurfaceElevated,
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) FocusColors.Indigo else FocusColors.HairlineBorder,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onSelectThemeMode(mode) }
                                    .padding(vertical = 10.dp)
                                    .testTag("theme_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) FocusColors.Indigo else FocusColors.TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recent Blocks (Collapsible, with count-preserving Clear Details action)
        item(key = "recent_blocks") {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "Recent Blocks",
                subtitle = "Saved only on your phone. Open to view or clear names while keeping your totals.",
            )
        }

        item {
            val timeFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { recentBlocksExpanded = !recentBlocksExpanded }
                            .testTag("recent_blocks_header"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Recent Blocks",
                                style = MaterialTheme.typography.titleSmall,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            StatusPill(
                                text = "${uiState.recentBlockLogs.size}",
                                accentColor = if (uiState.recentBlockLogs.isNotEmpty()) FocusColors.Rose else FocusColors.TextMuted,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (uiState.recentBlockLogs.isNotEmpty()) {
                                TextButton(
                                    onClick = { showClearRecentDialog = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("clear_recent_blocks_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Clear recent block details",
                                        tint = FocusColors.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = " Clear",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FocusColors.TextSecondary,
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (recentBlocksExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (recentBlocksExpanded) "Collapse recent blocks" else "Expand recent blocks",
                                tint = FocusColors.TextMuted,
                            )
                        }
                    }

                    AnimatedVisibility(visible = recentBlocksExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (uiState.recentBlockLogs.isEmpty()) {
                                Text(
                                    text = "No recent block names to show. Your totals are still tracked above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = FocusColors.TextMuted,
                                )
                            } else {
                                uiState.recentBlockLogs.forEach { entry ->
                                    val sourceLabel = when (entry.source) {
                                        BlockSource.APP_TIMER -> "App timer"
                                        BlockSource.ACCESSIBILITY_BROWSER -> "Browser"
                                        BlockSource.ACCESSIBILITY_PLAY_STORE -> "App / Play Store"
                                        BlockSource.ACCESSIBILITY_SETTINGS_TAMPER -> "Settings guard"
                                        BlockSource.DNS_VPN -> "DNS"
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = entry.target,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = FocusColors.TextPrimary,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "$sourceLabel, ${timeFmt.format(Date(entry.timestampEpochMs))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = FocusColors.TextMuted,
                                            )
                                        }
                                        StatusPill(text = "Blocked", accentColor = FocusColors.Rose)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // About Sentinel (very last section in the app)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "About",
                subtitle = "App details, privacy promise, and open-source credits",
            )
        }

        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                onClick = { showAboutDialog = true },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "About Sentinel",
                        tint = FocusColors.Indigo,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "About Sentinel (v$appVersionName)",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Privacy promise, open-source credits, and app info",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = FocusColors.TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun MissingPermissionsRequiredDialog(
    usageAccessGranted: Boolean,
    accessibilityGranted: Boolean,
    deviceAdminGranted: Boolean,
    onOpenUsageAccess: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenDeviceAdmin: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        icon = {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = FocusColors.Amber,
            )
        },
        title = {
            Text(
                text = "Grant permissions first",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Turn on all 3 required permissions before turning on Sentinel Shield so you do not get locked out of Settings while setting up. Everything stays offline on your phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                if (!usageAccessGranted) {
                    OutlinedButton(
                        onClick = onOpenUsageAccess,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.7f)),
                    ) {
                        Text("Enable Usage Access", color = FocusColors.Indigo, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (!accessibilityGranted) {
                    OutlinedButton(
                        onClick = onOpenAccessibility,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.7f)),
                    ) {
                        Text("Enable Accessibility Service", color = FocusColors.Indigo, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (!deviceAdminGranted) {
                    OutlinedButton(
                        onClick = onOpenDeviceAdmin,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.7f)),
                    ) {
                        Text("Enable Device Admin", color = FocusColors.Indigo, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = FocusColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun AboutSentinelDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        icon = {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = FocusColors.Indigo,
            )
        },
        title = {
            Text(
                text = "About Sentinel",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Thank you for using Sentinel. This app is built to help you take back your time and stay in charge of your phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextPrimary,
                )
                Text(
                    text = "Private by default: Sentinel has no servers, accounts, or tracking. When the extra website blocker is on, normal websites only use your Wi-Fi or mobile carrier's DNS unless you turn on Backup DNS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.Emerald,
                )
                Text(
                    text = "Open-Source Credits & Thanks:",
                    style = MaterialTheme.typography.labelMedium,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "• SlideGrid (legoninjago161514-a11y/15-puzzle-solver, MIT) for sliding tile puzzle mechanics\n" +
                        "• Nikaalo (coding-king-sk/nikaalo-game, MIT) for Traffic Unblock levels & engine ideas\n" +
                        "• 2048 Compose (vlibrovs/2048 by Vladyslav Librovskyi, MIT) for 2048 merge mechanics\n" +
                        "• AndroidX, Jetpack Compose, Room, DataStore & Kotlin teams for the open-source tools powering Sentinel",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = FocusColors.Indigo, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun ScheduleTimeEditorDialog(
    schedule: FocusSchedule,
    onDismiss: () -> Unit,
    onSave: (FocusSchedule) -> Unit,
) {
    var startHour by remember(schedule) { mutableIntStateOf(schedule.startHour) }
    var endHour by remember(schedule) { mutableIntStateOf(schedule.endHour) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        title = {
            Text(
                text = "Edit ${schedule.name}",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Strict Lock engages automatically during this daily window (overnight windows wrap past midnight).",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                HourStepperRow(
                    label = "Start Hour",
                    hour = startHour,
                    onDecrement = { startHour = (startHour + 23) % 24 },
                    onIncrement = { startHour = (startHour + 1) % 24 },
                )
                HourStepperRow(
                    label = "End Hour",
                    hour = endHour,
                    onDecrement = { endHour = (endHour + 23) % 24 },
                    onIncrement = { endHour = (endHour + 1) % 24 },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (startHour != endHour) {
                        onSave(schedule.copy(startHour = startHour, startMinute = 0, endHour = endHour, endMinute = 0))
                    }
                },
                enabled = startHour != endHour,
            ) {
                Text(
                    text = "Save",
                    color = if (startHour != endHour) FocusColors.Emerald else FocusColors.TextMuted,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun HourStepperRow(
    label: String,
    hour: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FocusColors.SurfaceElevated)
            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = FocusColors.TextPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDecrement) { Text("−", color = FocusColors.Indigo, fontWeight = FontWeight.Bold) }
            Text(
                text = "%02d:00".format(hour),
                style = MaterialTheme.typography.titleSmall.merge(TabularNumStyle),
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onIncrement) { Text("+", color = FocusColors.Indigo, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun PermissionChecklistCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isGranted: Boolean,
    grantedLabel: String,
    missingLabel: String,
    missingAccentColor: Color = FocusColors.Rose,
    onClick: () -> Unit,
) {
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) FocusColors.Emerald else FocusColors.Indigo,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextSecondary,
                )
            }
            StatusPill(
                text = if (isGranted) grantedLabel else missingLabel,
                accentColor = if (isGranted) FocusColors.Emerald else missingAccentColor,
            )
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = FocusColors.TextMuted,
            )
        }
    }
}

@Composable
private fun StorageRecoveryModeCard(
    recoveryTimer: com.sentinel.app.core.data.security.RecoveryTimerState,
    onStart24HourRecovery: () -> Unit,
    onCompleteRecoveryReset: () -> Unit,
) {
    var nowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var nowEpoch by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(recoveryTimer.isActive) {
        while (recoveryTimer.isActive) {
            nowElapsed = SystemClock.elapsedRealtime()
            nowEpoch = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }

    val remainingMs = RecoveryTimerEngine.remainingMs(recoveryTimer, nowElapsed, nowEpoch)
    val progress = RecoveryTimerEngine.progressFraction(recoveryTimer, nowElapsed, nowEpoch)
    val isTimerReady = RecoveryTimerEngine.isReadyToReset(recoveryTimer, nowElapsed, nowEpoch)

    ShadcnCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("storage_recovery_card"),
        borderColor = if (isTimerReady) FocusColors.Emerald.copy(alpha = 0.75f) else FocusColors.Rose.copy(alpha = 0.75f),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (isTimerReady) Icons.Default.Timer else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isTimerReady) FocusColors.Emerald else FocusColors.Rose,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Settings need recovery",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isTimerReady) FocusColors.Emerald else FocusColors.Rose,
                        fontWeight = FontWeight.Bold,
                    )
                }
                StatusPill(
                    text = when {
                        isTimerReady -> "READY"
                        recoveryTimer.isActive -> "24H TIMER"
                        else -> "LOCKED"
                    },
                    accentColor = when {
                        isTimerReady -> FocusColors.Emerald
                        recoveryTimer.isActive -> FocusColors.Amber
                        else -> FocusColors.Rose
                    },
                )
            }

            Text(
                text = "Your settings file could not be read, so Sentinel kept Strict Lock on to protect your blocks. Your blocked apps, websites, and daily limits are safe.",
                style = MaterialTheme.typography.labelSmall,
                color = FocusColors.TextSecondary,
            )

            when {
                !recoveryTimer.isActive -> {
                    Text(
                        text = "Start the 24-hour recovery timer below to set a new password and pattern.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextPrimary,
                    )
                    OutlinedButton(
                        onClick = onStart24HourRecovery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_storage_recovery_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Amber.copy(alpha = 0.75f)),
                    ) {
                        Text(
                            text = "Start 24-hour recovery timer",
                            color = FocusColors.Amber,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                !isTimerReady -> {
                    Text(
                        text = RecoveryTimerEngine.formatRemaining(remainingMs),
                        style = MaterialTheme.typography.titleLarge.merge(TabularNumStyle),
                        color = FocusColors.Amber,
                        fontWeight = FontWeight.Bold,
                    )
                    GradientProgressBar(progress = progress, height = 6.dp)
                    Text(
                        text = "Your countdown keeps running offline and after restarts. Come back when it finishes to set a new password and pattern.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextSecondary,
                    )
                }
                else -> {
                    Text(
                        text = "Your 24-hour wait is over. Set a new password, pattern, and recovery code.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.Emerald,
                    )
                    OutlinedButton(
                        onClick = onCompleteRecoveryReset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("complete_storage_recovery_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.8f)),
                    ) {
                        Text(
                            text = "Set new password and pattern",
                            color = FocusColors.Emerald,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
