package com.sentinel.app.ui.shield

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnLock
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sentinel.app.R
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.schedule.FocusScheduleEvaluator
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
    onTestShield: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var editingNote by remember { mutableStateOf(false) }
    var showStrictWarning by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<FocusSchedule?>(null) }
    var noteDraft by remember(uiState.settings.motivationNote) {
        mutableStateOf(uiState.settings.motivationNote)
    }

    val isManualLocked = uiState.settings.isStrictLockEnabled
    val isScheduleActive = uiState.activeScheduleName != null
    val isEffectivelyLocked = isManualLocked || isScheduleActive
    val inTempUnlock = uiState.settings.isInTemporaryUnlockWindow()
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

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(FocusColors.Canvas)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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
                                    isEffectivelyLocked && inTempUnlock -> "5m TEMP UNLOCK"
                                    isManualLocked -> "STRICT LOCK ACTIVE"
                                    uiState.activeScheduleName != null -> "${uiState.activeScheduleName.uppercase()} ACTIVE"
                                    else -> "SHIELD STANDBY"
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
                            text = "Strict Anti-Tamper Lock",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (isManualLocked) {
                                "9-Layer Unlock Gauntlet required to weaken any rule"
                            } else if (!uiState.settings.hasCredentialsConfigured) {
                                "Tap to set up Master Password & 3×3 Pattern"
                            } else {
                                "Activate to guard timers, blocks, schedules & Settings"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = isManualLocked,
                        onCheckedChange = { targetEnabled ->
                            if (targetEnabled) {
                                if (uiState.settings.hasCredentialsConfigured) {
                                    showStrictWarning = true
                                } else {
                                    onOpenFullScreenCredentialsSetup()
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
                                    text = "Android allows uninstalling Sentinel until both Device Admin and Accessibility Service are enabled (works with VPN off).",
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
                                    text = "Private DNS May Bypass Local DNS VPN",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = FocusColors.Amber,
                                    fontWeight = FontWeight.Bold,
                                )
                                val hostSuffix = uiState.permissions.privateDnsServerHost?.let { " ($it)" }.orEmpty()
                                Text(
                                    text = "Android Private DNS$hostSuffix or Chrome Secure DNS sends DNS traffic around the optional VPN. Browser guards still work as backup. Turn Private DNS off if you want full DNS blocking.",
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
                                text = "Open Network & Private DNS Settings",
                                color = FocusColors.Amber,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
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

                    if (uiState.mostResistedTargets.isNotEmpty()) {
                        val maxCount = uiState.mostResistedTargets.maxOf { it.count }.coerceAtLeast(1)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FocusColors.SurfaceElevated)
                                .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "MOST-RESISTED THIS WEEK",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextMuted,
                                fontWeight = FontWeight.Bold,
                            )
                            for (stat in uiState.mostResistedTargets) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = stat.target,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = FocusColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${stat.count} blocked",
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                                            color = FocusColors.Rose,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    GradientProgressBar(
                                        progress = stat.count.toFloat() / maxCount.toFloat(),
                                        height = 5.dp,
                                        brush = Brush.horizontalGradient(listOf(FocusColors.Rose, FocusColors.Amber)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scheduled Focus Profiles Card
        item {
            SectionHeader(
                title = "Scheduled Focus Profiles",
                subtitle = "Auto-engage Strict Lock during your focus or sleep windows",
            )
        }

        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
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
                                    if (targetEnabled && !uiState.settings.hasCredentialsConfigured) {
                                        onOpenFullScreenCredentialsSetup()
                                    } else {
                                        val requiresGauntlet = !targetEnabled && isEffectivelyLocked
                                        onToggleSchedule(schedule, targetEnabled, requiresGauntlet)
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

        // Editable Purpose & Motivation Note Card (always editable freely — no gauntlet needed)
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

        // System Permissions Checklist
        item {
            SectionHeader(
                title = "System Permissions",
                subtitle = "Grant all 3 core layers for full protection (works with ProtonVPN & other VPNs)",
            )
        }

        item {
            PermissionChecklistCard(
                icon = Icons.Default.QueryStats,
                title = "Usage Access",
                subtitle = "Tracks daily app usage timers accurately",
                isGranted = uiState.permissions.usageAccessGranted,
                grantedLabel = "Granted",
                missingLabel = "Required",
                onClick = onOpenUsageAccessSettings,
            )
        }

        item {
            PermissionChecklistCard(
                icon = Icons.Default.AccessibilityNew,
                title = "Accessibility Service",
                subtitle = "Blocks apps, websites in browsers, Play Store & Settings tampering",
                isGranted = uiState.permissions.accessibilityGranted,
                grantedLabel = "Active",
                missingLabel = "Required",
                onClick = onOpenAccessibilitySettings,
            )
        }

        item {
            PermissionChecklistCard(
                icon = Icons.Default.AdminPanelSettings,
                title = "Device Admin",
                subtitle = "Prevents impulsive uninstallation & alerts if revoked",
                isGranted = uiState.permissions.deviceAdminGranted,
                grantedLabel = "Active",
                missingLabel = "Required",
                onClick = onOpenDeviceAdminSettings,
            )
        }

        item {
            PermissionChecklistCard(
                icon = Icons.Default.VpnLock,
                title = "Deep DNS Shield (Optional)",
                subtitle = "Extra on-device DNS blocker for unlisted browsers. Leave off if you use ProtonVPN or another VPN.",
                isGranted = uiState.permissions.vpnRunning,
                grantedLabel = "Active",
                missingLabel = "Optional",
                missingAccentColor = FocusColors.TextSecondary,
                onClick = { onToggleVpn(!uiState.permissions.vpnRunning) },
            )
        }

        // Test Shield & Local Block Log
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "Diagnostics and recent blocks",
                subtitle = "Check that your block screen works and see what Sentinel caught on this phone",
            )
        }

        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Test block screen",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Opens a sample block screen right now so you can confirm it appears.",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = onTestShield,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "Test",
                            color = FocusColors.Indigo,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        item {
            val timeFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Recent local blocks",
                        style = MaterialTheme.typography.titleSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (uiState.recentBlockLogs.isEmpty()) {
                        Text(
                            text = "No blocks recorded yet. Everything stays stored on your phone.",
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
            ) {
                Text("Save", color = FocusColors.Emerald, fontWeight = FontWeight.Bold)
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
