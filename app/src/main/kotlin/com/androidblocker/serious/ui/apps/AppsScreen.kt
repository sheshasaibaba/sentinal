package com.androidblocker.serious.ui.apps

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
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidblocker.serious.ui.theme.FocusColors
import com.androidblocker.serious.ui.theme.GradientButton
import com.androidblocker.serious.ui.theme.GradientProgressBar
import com.androidblocker.serious.ui.theme.ShadcnCard
import com.androidblocker.serious.ui.theme.StatusPill
import com.androidblocker.serious.ui.theme.TabularNumStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    uiState: AppsUiState,
    onSearchQueryChange: (String) -> Unit,
    onSaveLimit: (packageName: String, appName: String, newLimitMinutes: Int, requiresGauntlet: Boolean) -> Unit,
    onDeleteLimit: (packageName: String, requiresGauntlet: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedItem by remember { mutableStateOf<AppRowItem?>(null) }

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
                    text = "Set daily allowances or instant-block installed apps",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            }
            if (uiState.isStrictLockEnabled) {
                StatusPill(text = "LOCKED", accentColor = FocusColors.Indigo)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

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
                    val existing = current.limit
                    val isIncreasingExisting = existing != null && newMinutes > existing.dailyLimitMinutes
                    val requiresGauntlet = uiState.isStrictLockEnabled && isIncreasingExisting
                    selectedItem = null
                    onSaveLimit(current.app.packageName, current.app.appName, newMinutes, requiresGauntlet)
                },
                onDelete = {
                    val requiresGauntlet = uiState.isStrictLockEnabled && current.limit != null
                    selectedItem = null
                    onDeleteLimit(current.app.packageName, requiresGauntlet)
                },
            )
        }
    }
}

@Composable
private fun AppTimerRow(
    item: AppRowItem,
    onClick: () -> Unit,
) {
    val limit = item.limit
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
            if (item.app.icon != null) {
                Image(
                    bitmap = item.app.icon,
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
                Text(
                    text = item.app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            when {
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
    val willTriggerGauntletOnSave = isStrictLockEnabled && existing != null && selectedMinutes > existing.dailyLimitMinutes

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
                customInput = digits
                digits.toIntOrNull()?.let { selectedMinutes = it }
            },
            label = { Text("Custom daily minutes", color = FocusColors.TextSecondary) },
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
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (willTriggerGauntletOnSave) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Verify 7-Layer Gauntlet to Increase", fontWeight = FontWeight.SemiBold)
            } else {
                Text(
                    text = if (selectedMinutes == 0) "Instant Block App" else "Save ${selectedMinutes}m Daily Limit",
                    fontWeight = FontWeight.SemiBold,
                )
            }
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
                    text = if (isStrictLockEnabled) "Remove Limit (Requires Gauntlet)" else "Remove Limit",
                    color = FocusColors.Rose,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
