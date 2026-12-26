package com.sentinel.app.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.GradientProgressBar
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.ui.theme.TabularNumStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    uiState: AppsUiState,
    activeRewireCount: Int = 0,
    activeRewireMaxPhase: Int = 0,
    onSearchQueryChange: (String) -> Unit,
    onSaveLimit: (packageName: String, appName: String, newLimitMinutes: Int, requiresGauntlet: Boolean) -> Unit,
    onDeleteLimit: (packageName: String, requiresGauntlet: Boolean) -> Unit,
    onEnableRewire: (packageName: String, appName: String) -> Unit = { _, _ -> },
    onDisableRewire: (packageName: String, appName: String, requiresGauntlet: Boolean) -> Unit = { _, _, _ -> },
    loadAppIcon: suspend (String) -> ImageBitmap? = { null },
    modifier: Modifier = Modifier,
) {
    var selectedItem by remember { mutableStateOf<AppRowItem?>(null) }
    var pendingTightenConfirmation by remember { mutableStateOf<Pair<AppRowItem, Int>?>(null) }
    var pendingRewireEnable by remember { mutableStateOf<AppRowItem?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(FocusColors.Canvas)
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "App Timers",
                    style = MaterialTheme.typography.headlineSmall,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Tap any app to set a daily limit or turn on Rewire Mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
            if (uiState.isStrictLockEnabled) {
                StatusPill(text = "LOCKED", accentColor = FocusColors.Indigo)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Rewire Mode overview banner (lives here alongside per-app timers & Rewire toggles)
        ShadcnCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = if (activeRewireCount > 0) {
                FocusColors.Indigo.copy(alpha = 0.6f)
            } else {
                FocusColors.HairlineBorder
            },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Rewire Mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (activeRewireCount > 0) {
                            "$activeRewireCount active, up to Step $activeRewireMaxPhase of 4. Tap any app to change."
                        } else {
                            "Cut back gradually in 4 steps. Tap any app below to start."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextSecondary,
                    )
                }
                StatusPill(
                    text = if (activeRewireCount > 0) "ACTIVE" else "4 STEPS",
                    accentColor = if (activeRewireCount > 0) FocusColors.Indigo else FocusColors.TextMuted,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("Search installed apps…", color = FocusColors.TextMuted) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = FocusColors.TextSecondary)
            },
            trailingIcon = {
                if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = FocusColors.TextSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = FocusColors.SurfaceCard,
                unfocusedContainerColor = FocusColors.SurfaceCard,
                focusedBorderColor = FocusColors.Indigo,
                unfocusedBorderColor = FocusColors.HairlineBorder,
                focusedTextColor = FocusColors.TextPrimary,
                unfocusedTextColor = FocusColors.TextPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("apps_search_input"),
        )

        Spacer(modifier = Modifier.height(14.dp))

        if (uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = FocusColors.Indigo)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(uiState.apps, key = { it.app.packageName }) { item ->
                    AppTimerRow(
                        item = item,
                        loadAppIcon = loadAppIcon,
                        onClick = { selectedItem = item },
                    )
                }
            }
        }
    }

    selectedItem?.let { current ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedItem = null },
            sheetState = sheetState,
            containerColor = FocusColors.SurfaceCard,
            contentColor = FocusColors.TextPrimary,
        ) {
            AppTimerBottomSheetContent(
                item = current,
                isStrictLockEnabled = uiState.isStrictLockEnabled,
                onSave = { newMinutes ->
                    val policy = evaluateAppTimerChange(
                        existingLimitMinutes = current.limit?.dailyLimitMinutes,
                        newLimitMinutes = newMinutes,
                        isStrictLockEnabled = uiState.isStrictLockEnabled,
                    )
                    selectedItem = null
                    when (policy) {
                        AppTimerChangePolicy.REQUIRE_GAUNTLET -> {
                            onSaveLimit(current.app.packageName, current.app.appName, newMinutes, true)
                        }
                        AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN -> {
                            pendingTightenConfirmation = current to newMinutes
                        }
                        AppTimerChangePolicy.ALLOW_DIRECT -> {
                            onSaveLimit(current.app.packageName, current.app.appName, newMinutes, false)
                        }
                    }
                },
                onDelete = {
                    val requiresGauntlet = uiState.isStrictLockEnabled && current.limit != null
                    selectedItem = null
                    onDeleteLimit(current.app.packageName, requiresGauntlet)
                },
                onToggleRewire = { enable ->
                    selectedItem = null
                    if (enable) {
                        pendingRewireEnable = current
                    } else {
                        onDisableRewire(
                            current.app.packageName,
                            current.app.appName,
                            uiState.isStrictLockEnabled,
                        )
                    }
                },
            )
        }
    }

    pendingTightenConfirmation?.let { (item, newMinutes) ->
        val existingMinutes = item.limit?.dailyLimitMinutes
        val newLabel = if (newMinutes == 0) "instant block (0m)" else "${newMinutes}m per day"
        val title = when {
            existingMinutes == null && newMinutes == 0 -> "Block ${item.app.appName}?"
            existingMinutes == null -> "Set ${item.app.appName} to ${newMinutes}m?"
            newMinutes == 0 -> "Change ${item.app.appName} to instant block?"
            else -> "Lower ${item.app.appName} to ${newMinutes}m?"
        }
        val body = if (existingMinutes != null) {
            "You are lowering ${item.app.appName} from ${existingMinutes}m to $newLabel. Because Strict Lock is on, you cannot raise this limit back up or remove it without going through the full Unlock Gauntlet."
        } else {
            "You are setting ${item.app.appName} to $newLabel while Strict Lock is on. Once saved, you cannot raise this limit or remove it without going through the full Unlock Gauntlet."
        }
        AlertDialog(
            onDismissRequest = { pendingTightenConfirmation = null },
            containerColor = FocusColors.SurfaceCard,
            icon = {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = FocusColors.Amber,
                )
            },
            title = {
                Text(
                    text = title,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingTightenConfirmation = null
                        onSaveLimit(item.app.packageName, item.app.appName, newMinutes, false)
                    },
                ) {
                    Text(
                        text = if (existingMinutes != null) "Yes, lower limit" else "Yes, set limit",
                        color = FocusColors.Amber,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingTightenConfirmation = null }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }

    pendingRewireEnable?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingRewireEnable = null },
            containerColor = FocusColors.SurfaceCard,
            icon = {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = FocusColors.Amber,
                )
            },
            title = {
                Text(
                    text = "Turn on Rewire Mode for ${item.app.appName}?",
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "This starts a 4-step cutback for ${item.app.appName}. If Strict Lock is on, turning it off later requires the Unlock Gauntlet. Are you sure?",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRewireEnable = null
                        onEnableRewire(item.app.packageName, item.app.appName)
                    },
                ) {
                    Text("Turn on", color = FocusColors.Indigo, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRewireEnable = null }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun AppTimerRow(
    item: AppRowItem,
    loadAppIcon: suspend (String) -> ImageBitmap?,
    onClick: () -> Unit,
) {
    val limit = item.limit
    val iconBitmap by produceState(initialValue = item.app.icon, key1 = item.app.packageName) {
        if (value == null) {
            value = loadAppIcon(item.app.packageName)
        }
    }
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (limit != null) FocusColors.Indigo.copy(alpha = 0.45f) else FocusColors.HairlineBorder,
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val resolvedIcon = iconBitmap
            if (resolvedIcon != null) {
                Image(
                    bitmap = resolvedIcon,
                    contentDescription = item.app.appName,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(FocusColors.SurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Apps, contentDescription = null, tint = FocusColors.TextSecondary)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.app.appName,
                    style = MaterialTheme.typography.titleSmall,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitleText = when {
                    item.rewireSchedule != null -> "Rewire Step ${item.rewireSchedule.phase.level} of 4"
                    limit != null && limit.dailyLimitMinutes == 0 -> "Blocked all day"
                    limit != null -> "${limit.usedMinutesToday}m used today"
                    else -> "No limit set"
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            when {
                item.rewireSchedule != null -> {
                    StatusPill(
                        text = "Step ${item.rewireSchedule.phase.level}/4",
                        accentColor = FocusColors.Indigo,
                    )
                }
                limit == null -> {
                    StatusPill(text = "Unlimited", accentColor = FocusColors.TextMuted)
                }
                limit.dailyLimitMinutes == 0 || limit.isBlocked -> {
                    StatusPill(text = "Blocked", accentColor = FocusColors.Rose)
                }
                else -> {
                    StatusPill(
                        text = "${limit.remainingMinutes}m / ${limit.dailyLimitMinutes}m",
                        accentColor = FocusColors.Emerald,
                    )
                }
            }
        }

        if (limit != null) {
            Spacer(modifier = Modifier.height(10.dp))
            GradientProgressBar(
                progress = limit.remainingProgress,
                brush = if (limit.dailyLimitMinutes == 0 || limit.isBlocked) {
                    Brush.horizontalGradient(listOf(FocusColors.Rose, FocusColors.Rose))
                } else {
                    FocusColors.PrimaryGradient
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppTimerBottomSheetContent(
    item: AppRowItem,
    isStrictLockEnabled: Boolean,
    onSave: (Int) -> Unit,
    onDelete: () -> Unit,
    onToggleRewire: (Boolean) -> Unit,
) {
    val existing = item.limit
    val presets = listOf(
        0 to "0m Block",
        15 to "15m",
        30 to "30m",
        45 to "45m",
        60 to "1h",
        120 to "2h",
    )
    var selectedMinutes by remember { mutableIntStateOf(existing?.dailyLimitMinutes ?: 30) }
    var customInput by remember { mutableStateOf("") }

    val usedToday = existing?.usedMinutesToday ?: 0
    val remaining = (selectedMinutes - usedToday).coerceAtLeast(0)
    val progress = if (selectedMinutes <= 0) 0f else (remaining.toFloat() / selectedMinutes.toFloat()).coerceIn(0f, 1f)
    val changePolicy = evaluateAppTimerChange(
        existingLimitMinutes = existing?.dailyLimitMinutes,
        newLimitMinutes = selectedMinutes,
        isStrictLockEnabled = isStrictLockEnabled,
    )
    val willTriggerGauntletOnSave = changePolicy == AppTimerChangePolicy.REQUIRE_GAUNTLET

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.Timer, contentDescription = null, tint = FocusColors.Indigo)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.app.appName,
                    style = MaterialTheme.typography.titleLarge,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Daily usage timer",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
            Text(
                text = if (selectedMinutes == 0) "BLOCKED" else "${remaining}m left",
                style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                color = if (selectedMinutes == 0) FocusColors.Rose else FocusColors.Emerald,
                fontWeight = FontWeight.Bold,
            )
        }

        GradientProgressBar(
            progress = progress,
            height = 8.dp,
            brush = if (selectedMinutes == 0) {
                Brush.horizontalGradient(listOf(FocusColors.Rose, FocusColors.Rose))
            } else {
                FocusColors.PrimaryGradient
            },
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { (minutes, label) ->
                val isSelected = selectedMinutes == minutes && customInput.isEmpty()
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isSelected) FocusColors.Indigo.copy(alpha = 0.24f) else FocusColors.SurfaceElevated,
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) FocusColors.Indigo else FocusColors.HairlineBorder,
                            shape = CircleShape,
                        )
                        .clickable {
                            customInput = ""
                            selectedMinutes = minutes
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                        color = if (isSelected) FocusColors.TextPrimary else FocusColors.TextSecondary,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        OutlinedTextField(
            value = customInput,
            onValueChange = { raw ->
                val digits = raw.filter { it.isDigit() }.take(4)
                val parsed = digits.toIntOrNull()
                if (parsed != null) {
                    val clamped = parsed.coerceAtMost(1440)
                    customInput = clamped.toString()
                    selectedMinutes = clamped
                } else {
                    customInput = ""
                }
            },
            label = { Text("Custom daily minutes (0–1440)", color = FocusColors.TextSecondary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = FocusColors.Indigo,
                unfocusedBorderColor = FocusColors.HairlineBorder,
                focusedTextColor = FocusColors.TextPrimary,
                unfocusedTextColor = FocusColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        GradientButton(
            onClick = { onSave(selectedMinutes) },
            enabled = customInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (willTriggerGauntletOnSave) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Unlock Gauntlet Needed to Raise Limit", fontWeight = FontWeight.SemiBold)
            } else {
                Text(
                    text = if (selectedMinutes == 0) "Block App Right Away" else "Save ${selectedMinutes}m Daily Limit",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val isRewireActive = item.rewireSchedule != null
        OutlinedButton(
            onClick = { onToggleRewire(!isRewireActive) },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.65f)),
        ) {
            Text(
                text = if (isRewireActive) {
                    if (isStrictLockEnabled) {
                        "Turn Off Rewire Mode (Unlock Gauntlet)"
                    } else {
                        "Turn Off Rewire Mode (Step ${item.rewireSchedule.phase.level})"
                    }
                } else {
                    "Start Rewire Mode (4-Step Cutback)"
                },
                color = FocusColors.Indigo,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (existing != null) {
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, FocusColors.Rose.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = FocusColors.Rose,
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    text = if (isStrictLockEnabled) "Remove Limit (Unlock Gauntlet)" else "Remove Limit",
                    color = FocusColors.Rose,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
