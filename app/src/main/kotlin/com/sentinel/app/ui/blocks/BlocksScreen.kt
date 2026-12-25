package com.sentinel.app.ui.blocks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Shop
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sentinel.app.core.data.model.BlockedTarget
import com.sentinel.app.core.data.repository.DefaultBlockRules
import com.sentinel.app.core.data.repository.PopularAppPreset
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.SectionHeader
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill

private data class PendingBlockConfirm(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlocksScreen(
    uiState: BlocksUiState,
    installedApps: List<Pair<String, String>> = emptyList(),
    onAddUninstalledApp: (String) -> Unit,
    onAddPopularAppsBatch: (List<String>) -> Unit,
    onAddWebsite: (String) -> Unit,
    onRequestDeleteTarget: (target: BlockedTarget, requiresGauntlet: Boolean) -> Unit,
    onAddCustomBrowser: (packageName: String, label: String) -> Unit = { _, _ -> },
    onRequestRemoveCustomBrowser: (packageName: String, label: String, requiresGauntlet: Boolean) -> Unit = { _, _, _ -> },
    onToggleBlockUnsupportedBrowsers: (enable: Boolean, requiresGauntlet: Boolean) -> Unit = { _, _ -> },
    onToggleAdultContentBlock: (enable: Boolean, requiresGauntlet: Boolean) -> Unit = { _, _ -> },
    onToggleRewireDomain: (domain: String, enable: Boolean, requiresGauntlet: Boolean) -> Unit = { _, _, _ -> },
    onClearFeedback: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var appNameInput by remember { mutableStateOf("") }
    var websiteInput by remember { mutableStateOf("") }
    var adultWebsiteInput by remember { mutableStateOf("") }
    var showAddAppBrowserDialog by remember { mutableStateOf(false) }
    var showPickInstalledAppDialog by remember { mutableStateOf(false) }
    var popularAppsExpanded by rememberSaveable { mutableStateOf(false) }
    var browsersExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<PendingBlockConfirm?>(null) }

    val confirmBeforeGuardedAdd: (title: String, detail: String, confirmLabel: String, action: () -> Unit) -> Unit =
        { title, detail, confirmLabel, action ->
            pendingConfirm = PendingBlockConfirm(
                title = title,
                message = "$detail If Strict Lock is on, removing or turning this off later will take some time and require going through the unlock gauntlet. Are you sure?",
                confirmLabel = confirmLabel,
                onConfirm = action,
            )
        }

    LaunchedEffect(uiState.feedbackMessage) {
        if (uiState.feedbackMessage != null) {
            kotlinx.coroutines.delay(3_500L)
            onClearFeedback()
        }
    }

    if (showPickInstalledAppDialog) {
        PickInstalledAppToBlockDialog(
            installedApps = installedApps,
            alreadyBlockedNames = remember(uiState.uninstalledApps) {
                uiState.uninstalledApps.map { it.value.trim().lowercase() }.toSet()
            },
            onDismiss = { showPickInstalledAppDialog = false },
            onSelectApp = { appName ->
                showPickInstalledAppDialog = false
                confirmBeforeGuardedAdd(
                    "Block $appName?",
                    "This blocks opening $appName, Play Store installs, and its website.",
                    "Block",
                ) {
                    onAddUninstalledApp(appName)
                }
            },
        )
    }

    if (showAddAppBrowserDialog) {
        AddCustomBrowserDialog(
            installedApps = installedApps,
            alreadyMonitoredPackages = remember(uiState.detectedBrowsers, uiState.customBrowserPackages) {
                uiState.detectedBrowsers.filter { it.isBuiltInSupported }.map { it.packageName }.toSet() +
                    uiState.customBrowserPackages
            },
            onDismiss = { showAddAppBrowserDialog = false },
            onSelectApp = { pkg, name ->
                showAddAppBrowserDialog = false
                confirmBeforeGuardedAdd(
                    "Monitor $name?",
                    "Sentinel will block listed websites inside $name.",
                    "Add browser",
                ) {
                    onAddCustomBrowser(pkg, name)
                }
            },
        )
    }

    pendingConfirm?.let { confirm ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            containerColor = FocusColors.SurfaceCard,
            title = {
                Text(
                    text = confirm.title,
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = confirm.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingConfirm = null
                        confirm.onConfirm()
                    },
                ) {
                    Text(confirm.confirmLabel, color = FocusColors.Rose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("Cancel", color = FocusColors.TextSecondary)
                }
            },
        )
    }

    // Map each preset's canonical key to its active BlockedTarget (if currently blocked)
    val blockedPresetTargets = remember(uiState.uninstalledApps) {
        buildMap<String, BlockedTarget> {
            for (target in uiState.uninstalledApps) {
                val preset = DefaultBlockRules.findPreset(target.value)
                if (preset != null) {
                    put(preset.canonicalKey, target)
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(FocusColors.Canvas)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Global Blocks",
                        style = MaterialTheme.typography.headlineSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Block distracting apps and websites across your browsers and in-app links",
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.TextSecondary,
                    )
                }
                if (uiState.isStrictLockEnabled) {
                    StatusPill(text = "LOCKED", accentColor = FocusColors.Indigo)
                }
            }
        }

        if (uiState.feedbackMessage != null) {
            item {
                ShadcnCard(
                    borderColor = FocusColors.Indigo.copy(alpha = 0.5f),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Text(
                        text = uiState.feedbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.TextPrimary,
                    )
                }
            }
        }

        // Quick-Block Popular Apps (Collapsible Tray)
        item {
            val blockedPopularCount = blockedPresetTargets.size
            val totalPopularCount = DefaultBlockRules.popularApps.size
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = FocusColors.Indigo.copy(alpha = 0.35f),
                contentPadding = PaddingValues(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { popularAppsExpanded = !popularAppsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Quick-Block Popular Apps",
                                style = MaterialTheme.typography.titleSmall,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "One tap blocks opening, Play Store & web domains",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                text = "$blockedPopularCount/$totalPopularCount",
                                accentColor = if (blockedPopularCount > 0) FocusColors.Rose else FocusColors.TextMuted,
                            )
                            Icon(
                                imageVector = if (popularAppsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (popularAppsExpanded) "Collapse popular apps" else "Expand popular apps",
                                tint = FocusColors.TextSecondary,
                            )
                        }
                    }

                    AnimatedVisibility(visible = popularAppsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (preset in DefaultBlockRules.popularApps) {
                                    val existingTarget = blockedPresetTargets[preset.canonicalKey]
                                    val isBlocked = existingTarget != null
                                    PopularAppChip(
                                        preset = preset,
                                        isBlocked = isBlocked,
                                        isStrictLockEnabled = uiState.isStrictLockEnabled,
                                        onClick = {
                                            if (existingTarget == null) {
                                                confirmBeforeGuardedAdd(
                                                    "Block ${preset.displayName}?",
                                                    "This blocks opening ${preset.displayName}, installing it, and visiting its website.",
                                                    "Block",
                                                ) {
                                                    onAddUninstalledApp(preset.displayName)
                                                }
                                            } else {
                                                onRequestDeleteTarget(existingTarget, uiState.isStrictLockEnabled)
                                            }
                                        },
                                    )
                                }
                            }

                            val unblockedSocials = remember(blockedPresetTargets) {
                                DefaultBlockRules.popularApps
                                    .filter { it.isSocialFeed && it.canonicalKey !in blockedPresetTargets }
                                    .map { it.displayName }
                            }
                            if (unblockedSocials.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        confirmBeforeGuardedAdd(
                                            "Block ${unblockedSocials.size} social apps?",
                                            "This blocks opening, installing, and visiting ${unblockedSocials.joinToString(", ")}.",
                                            "Block all",
                                        ) {
                                            onAddPopularAppsBatch(unblockedSocials)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, FocusColors.Rose.copy(alpha = 0.55f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = FocusColors.Rose,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .size(16.dp),
                                    )
                                    Text(
                                        text = "Block All Major Social Feeds (${unblockedSocials.size})",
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

        // Section A: Blocked Apps (Play Store, App Launch & Web)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "Blocked Apps",
                subtitle = "Blocks opening, Play Store installation & web domains everywhere",
                trailing = {
                    StatusPill(text = "${uiState.uninstalledApps.size} blocked", accentColor = FocusColors.Rose)
                },
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = appNameInput,
                        onValueChange = { appNameInput = it },
                        placeholder = { Text("Custom app name (e.g. Threads)", color = FocusColors.TextMuted) },
                        leadingIcon = {
                            Icon(Icons.Default.Shop, contentDescription = null, tint = FocusColors.Indigo)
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
                        modifier = Modifier.weight(1f),
                    )
                    GradientButton(
                        onClick = {
                            val trimmed = appNameInput.trim()
                            if (trimmed.isNotEmpty()) {
                                confirmBeforeGuardedAdd(
                                    "Block $trimmed?",
                                    "This blocks opening $trimmed and its website.",
                                    "Block",
                                ) {
                                    onAddUninstalledApp(trimmed)
                                    appNameInput = ""
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add app block")
                    }
                }

                if (installedApps.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showPickInstalledAppDialog = true },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.55f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Apps,
                            contentDescription = null,
                            tint = FocusColors.Indigo,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "Select an Installed App to Ban",
                            color = FocusColors.Indigo,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        if (uiState.uninstalledApps.isEmpty()) {
            item {
                ShadcnCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No apps blocked yet. Tap any popular app above or enter a custom name.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.TextMuted,
                    )
                }
            }
        } else {
            items(uiState.uninstalledApps, key = { "app_${it.id}" }) { target ->
                val derived = remember(target.value) {
                    DefaultBlockRules.deriveDomainsForAppName(target.value).take(3).joinToString(", ")
                }
                BlockedTargetRow(
                    title = target.value,
                    subtitle = "App + Play Store + $derived",
                    isStrictLockEnabled = uiState.isStrictLockEnabled,
                    onDelete = { onRequestDeleteTarget(target, uiState.isStrictLockEnabled) },
                )
            }
        }

        // Section B: Websites (All Browsers + Custom Tabs)
        item {
            Spacer(modifier = Modifier.height(8.dp))
            SectionHeader(
                title = "Websites (All Browsers)",
                subtitle = "Blocked in your browsers, in-app links, and the optional website blocker",
                trailing = {
                    StatusPill(text = "${uiState.websites.size} blocked", accentColor = FocusColors.Rose)
                },
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = websiteInput,
                    onValueChange = { websiteInput = it },
                    placeholder = { Text("Domain (e.g. reddit.com, x.com)", color = FocusColors.TextMuted) },
                    leadingIcon = {
                        Icon(Icons.Default.Language, contentDescription = null, tint = FocusColors.Violet)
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
                    modifier = Modifier.weight(1f),
                )
                GradientButton(
                    onClick = {
                        val trimmed = websiteInput.trim()
                        if (trimmed.isNotEmpty()) {
                            confirmBeforeGuardedAdd(
                                "Block $trimmed?",
                                "This blocks $trimmed across your browsers and in-app links.",
                                "Block",
                            ) {
                                onAddWebsite(trimmed)
                                websiteInput = ""
                            }
                        }
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add website block")
                }
            }
        }

        if (uiState.websites.isEmpty()) {
            item {
                ShadcnCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No websites blocked yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.TextMuted,
                    )
                }
            }
        } else {
            items(uiState.websites, key = { "site_${it.id}" }) { target ->
                val rewirePhase = uiState.rewireDomainPhases[target.value.trim().lowercase()]
                BlockedTargetRow(
                    title = target.value,
                    subtitle = if (rewirePhase != null) {
                        "Rewire Mode (Phase $rewirePhase/4) · Gradual web unwind"
                    } else {
                        "Blocked across Chrome, Firefox, Brave, Edge, Custom Tabs & monitored browsers"
                    },
                    isStrictLockEnabled = uiState.isStrictLockEnabled,
                    rewirePhase = rewirePhase,
                    onToggleRewire = {
                        val enabling = rewirePhase == null
                        onToggleRewireDomain(
                            target.value,
                            enabling,
                            !enabling && uiState.isStrictLockEnabled,
                        )
                    },
                    onDelete = { onRequestDeleteTarget(target, uiState.isStrictLockEnabled) },
                )
            }
        }

        // Section 2b: Adult Content Subsection (Blocked by Default)
        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "Adult content",
                subtitle = "Built-in list covering over 930,000 adult websites",
            )
        }

        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (uiState.isAdultContentBlockEnabled) {
                    FocusColors.Rose.copy(alpha = 0.55f)
                } else {
                    FocusColors.HairlineBorder
                },
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        tint = if (uiState.isAdultContentBlockEnabled) FocusColors.Rose else FocusColors.TextMuted,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Block adult websites",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Off by default. Blocks over 930,000 adult websites and subdomains when turned on.",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = uiState.isAdultContentBlockEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                confirmBeforeGuardedAdd(
                                    "Turn on adult website blocking?",
                                    "This blocks over 930,000 adult websites.",
                                    "Turn on",
                                ) {
                                    onToggleAdultContentBlock(true, false)
                                }
                            } else {
                                onToggleAdultContentBlock(false, uiState.isStrictLockEnabled)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = FocusColors.Rose,
                            uncheckedThumbColor = FocusColors.TextSecondary,
                            uncheckedTrackColor = FocusColors.HairlineBorder,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = adultWebsiteInput,
                        onValueChange = { adultWebsiteInput = it },
                        placeholder = {
                            Text("Add another adult site (e.g. site.com)", color = FocusColors.TextMuted)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = FocusColors.Rose,
                            unfocusedBorderColor = FocusColors.HairlineBorder,
                            focusedTextColor = FocusColors.TextPrimary,
                            unfocusedTextColor = FocusColors.TextPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    GradientButton(
                        onClick = {
                            val trimmed = adultWebsiteInput.trim()
                            if (trimmed.isNotEmpty()) {
                                confirmBeforeGuardedAdd(
                                    "Block $trimmed?",
                                    "This blocks $trimmed across your browsers and in-app links.",
                                    "Block",
                                ) {
                                    onAddWebsite(trimmed)
                                    adultWebsiteInput = ""
                                }
                            }
                        },
                        modifier = Modifier.height(52.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add adult site")
                    }
                }
            }
        }

        // Section 3: Protected Browsers (Collapsible Tray)
        item {
            Spacer(modifier = Modifier.height(6.dp))
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { browsersExpanded = !browsersExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Protected Browsers",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Works without VPN · ${uiState.detectedBrowsers.size} detected",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusPill(
                            text = if (uiState.blockUnsupportedBrowsers) "Strict" else "${uiState.detectedBrowsers.size}",
                            accentColor = if (uiState.blockUnsupportedBrowsers) FocusColors.Emerald else FocusColors.Indigo,
                        )
                        Icon(
                            imageVector = if (browsersExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (browsersExpanded) "Collapse browsers" else "Expand browsers",
                            tint = FocusColors.TextSecondary,
                        )
                    }
                }
            }
        }

        if (browsersExpanded) {

        item {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (uiState.blockUnsupportedBrowsers) {
                    FocusColors.Emerald.copy(alpha = 0.5f)
                } else {
                    FocusColors.HairlineBorder
                },
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = if (uiState.blockUnsupportedBrowsers) FocusColors.Emerald else FocusColors.Indigo,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Block Unsupported Browsers",
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Automatically block any newly installed or unlisted browser to prevent bypasses",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = uiState.blockUnsupportedBrowsers,
                        onCheckedChange = { enable ->
                            if (enable) {
                                confirmBeforeGuardedAdd(
                                    "Block unsupported browsers?",
                                    "Any unlisted or newly installed browser will be blocked.",
                                    "Turn on",
                                ) {
                                    onToggleBlockUnsupportedBrowsers(true, false)
                                }
                            } else {
                                onToggleBlockUnsupportedBrowsers(false, uiState.isStrictLockEnabled)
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

        items(uiState.detectedBrowsers, key = { "browser_${it.packageName}" }) { browser ->
            val isCustomMonitored = browser.packageName in uiState.customBrowserPackages
            val isProtected = browser.isBuiltInSupported || isCustomMonitored
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = if (isProtected) FocusColors.Emerald else FocusColors.Amber,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = browser.appName,
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when {
                                browser.isBuiltInSupported -> "Built-in URL bar & Safe-Tab protection"
                                isCustomMonitored -> "Custom monitored browser (no VPN needed)"
                                else -> "Unlisted browser. Tap Monitor to guard it."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    when {
                        browser.isBuiltInSupported -> {
                            StatusPill(text = "Protected", accentColor = FocusColors.Emerald)
                        }
                        isCustomMonitored -> {
                            StatusPill(text = "Monitored", accentColor = FocusColors.Emerald)
                            IconButton(
                                onClick = {
                                    onRequestRemoveCustomBrowser(
                                        browser.packageName,
                                        browser.appName,
                                        uiState.isStrictLockEnabled,
                                    )
                                },
                            ) {
                                Icon(
                                    imageVector = if (uiState.isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                                    contentDescription = "Remove monitored browser",
                                    tint = if (uiState.isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                                )
                            }
                        }
                        else -> {
                            OutlinedButton(
                                onClick = { onAddCustomBrowser(browser.packageName, browser.appName) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "+ Monitor",
                                    color = FocusColors.Indigo,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Custom-monitored apps that weren't auto-detected as standalone browsers (e.g. in-app WebView hosts)
        val detectedPkgSet = uiState.detectedBrowsers.map { it.packageName }.toSet()
        val extraMonitoredPkgs = uiState.customBrowserPackages.filter { it !in detectedPkgSet }.sorted()
        items(extraMonitoredPkgs, key = { "extra_browser_$it" }) { pkg ->
            val label = installedApps.firstOrNull { it.first == pkg }?.second ?: pkg
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = FocusColors.Emerald,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            color = FocusColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Custom monitored app (in-app browser URL guard)",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary,
                        )
                    }
                    StatusPill(text = "Monitored", accentColor = FocusColors.Emerald)
                    IconButton(
                        onClick = {
                            onRequestRemoveCustomBrowser(pkg, label, uiState.isStrictLockEnabled)
                        },
                    ) {
                        Icon(
                            imageVector = if (uiState.isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                            contentDescription = "Remove monitored app",
                            tint = if (uiState.isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                        )
                    }
                }
            }
        }

        if (installedApps.isNotEmpty()) {
            item {
                OutlinedButton(
                    onClick = { showAddAppBrowserDialog = true },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.55f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = FocusColors.Indigo,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Add Another Browser or In-App WebView",
                        color = FocusColors.Indigo,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun PickInstalledAppToBlockDialog(
    installedApps: List<Pair<String, String>>,
    alreadyBlockedNames: Set<String>,
    onDismiss: () -> Unit,
    onSelectApp: (appName: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, alreadyBlockedNames, query) {
        val q = query.trim().lowercase()
        installedApps
            .filter { (_, name) -> name.trim().lowercase() !in alreadyBlockedNames }
            .filter { (pkg, name) -> q.isEmpty() || name.lowercase().contains(q) || pkg.lowercase().contains(q) }
            .take(50)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        title = {
            Text(
                text = "Select App to Ban",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pick any installed app to block its launch, Play Store listing, and web domains.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search installed apps...", color = FocusColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FocusColors.Indigo,
                        unfocusedBorderColor = FocusColors.HairlineBorder,
                        focusedTextColor = FocusColors.TextPrimary,
                        unfocusedTextColor = FocusColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.first }) { (pkg, name) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FocusColors.SurfaceElevated)
                                .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
                                .clickable { onSelectApp(name) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextMuted,
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = "Ban app",
                                tint = FocusColors.Rose,
                                modifier = Modifier.size(18.dp),
                            )
                        }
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
private fun AddCustomBrowserDialog(
    installedApps: List<Pair<String, String>>,
    alreadyMonitoredPackages: Set<String>,
    onDismiss: () -> Unit,
    onSelectApp: (packageName: String, appName: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, alreadyMonitoredPackages, query) {
        val q = query.trim().lowercase()
        installedApps
            .filter { (pkg, _) -> pkg !in alreadyMonitoredPackages }
            .filter { (pkg, name) -> q.isEmpty() || name.lowercase().contains(q) || pkg.lowercase().contains(q) }
            .take(40)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        title = {
            Text(
                text = "Monitor Browser / App",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pick any unlisted browser or app with an in-app browser to inspect for blocked websites.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search installed apps...", color = FocusColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FocusColors.Indigo,
                        unfocusedBorderColor = FocusColors.HairlineBorder,
                        focusedTextColor = FocusColors.TextPrimary,
                        unfocusedTextColor = FocusColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.first }) { (pkg, name) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FocusColors.SurfaceElevated)
                                .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
                                .clickable { onSelectApp(pkg, name) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FocusColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextMuted,
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add",
                                tint = FocusColors.Indigo,
                                modifier = Modifier.size(18.dp),
                            )
                        }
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
private fun PopularAppChip(
    preset: PopularAppPreset,
    isBlocked: Boolean,
    isStrictLockEnabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = remember { RoundedCornerShape(10.dp) }
    val bgColor = if (isBlocked) FocusColors.Rose.copy(alpha = 0.18f) else FocusColors.SurfaceElevated
    val borderColor = if (isBlocked) FocusColors.Rose.copy(alpha = 0.65f) else FocusColors.HairlineBorder
    val contentColor = if (isBlocked) FocusColors.Rose else FocusColors.TextPrimary

    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = when {
                    isBlocked && isStrictLockEnabled -> Icons.Default.Lock
                    isBlocked -> Icons.Default.Check
                    else -> Icons.Default.Add
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = preset.displayName,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = if (isBlocked) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun BlockedTargetRow(
    title: String,
    subtitle: String,
    isStrictLockEnabled: Boolean,
    rewirePhase: Int? = null,
    onToggleRewire: (() -> Unit)? = null,
    onDelete: () -> Unit,
) {
    ShadcnCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Block,
                contentDescription = null,
                tint = if (rewirePhase != null) FocusColors.Indigo else FocusColors.Rose,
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
            if (onToggleRewire != null) {
                Box(modifier = Modifier.clickable(onClick = onToggleRewire)) {
                    StatusPill(
                        text = if (rewirePhase != null) "Rewire P$rewirePhase" else "Rewire",
                        accentColor = if (rewirePhase != null) FocusColors.Indigo else FocusColors.TextMuted,
                    )
                }
            } else {
                StatusPill(text = "Blocked", accentColor = FocusColors.Rose)
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = if (isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                    contentDescription = "Remove block",
                    tint = if (isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                )
            }
        }
    }
}
