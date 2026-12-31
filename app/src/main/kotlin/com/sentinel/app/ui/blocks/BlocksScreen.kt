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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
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
    // On-demand dialogs (no always-visible text inputs cluttering the screen)
    var showPickInstalledAppDialog by remember { mutableStateOf(false) }
    var showAddAppByNameDialog by remember { mutableStateOf(false) }
    var showAddWebsiteDialog by remember { mutableStateOf(false) }
    var showAddAdultSiteDialog by remember { mutableStateOf(false) }
    var showAddAppBrowserDialog by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<PendingBlockConfirm?>(null) }

    // Collapsible virtualized list trays (all collapsed by default for a clean screen)
    var appsListExpanded by rememberSaveable { mutableStateOf(false) }
    var websitesListExpanded by rememberSaveable { mutableStateOf(false) }
    var browsersListExpanded by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()

    LaunchedEffect(appsListExpanded) {
        if (appsListExpanded) {
            kotlinx.coroutines.delay(90L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "card_apps" }?.index
            if (idx != null) listState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(websitesListExpanded) {
        if (websitesListExpanded) {
            kotlinx.coroutines.delay(90L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "card_websites" }?.index
            if (idx != null) listState.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(browsersListExpanded) {
        if (browsersListExpanded) {
            kotlinx.coroutines.delay(110L)
            val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "card_browsers" }?.index
                ?: (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.animateScrollToItem(idx)
        }
    }

    val confirmBeforeGuardedAdd: (title: String, detail: String, confirmLabel: String, action: () -> Unit) -> Unit =
        { title, detail, confirmLabel, action ->
            pendingConfirm = PendingBlockConfirm(
                title = title,
                message = "$detail If Strict Lock is on, removing or turning this off later requires passing the Unlock Gauntlet. Are you sure?",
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

    // --- Dialogs ---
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

    if (showAddAppByNameDialog) {
        AddAppByNameDialog(
            onDismiss = { showAddAppByNameDialog = false },
            onSubmitAppName = { name ->
                showAddAppByNameDialog = false
                confirmBeforeGuardedAdd(
                    "Block $name?",
                    "This blocks opening $name, Play Store installs, and its website.",
                    "Block",
                ) {
                    onAddUninstalledApp(name)
                }
            },
        )
    }

    if (showAddWebsiteDialog) {
        AddWebsiteDialog(
            title = "Block a Website",
            subtitle = "Enter a website address (like reddit.com or x.com). It will be blocked in your browsers and app links.",
            placeholder = "reddit.com",
            onDismiss = { showAddWebsiteDialog = false },
            onSubmit = { domain ->
                showAddWebsiteDialog = false
                confirmBeforeGuardedAdd(
                    "Block $domain?",
                    "This blocks $domain in your browsers and app links.",
                    "Block",
                ) {
                    onAddWebsite(domain)
                }
            },
        )
    }

    if (showAddAdultSiteDialog) {
        AddWebsiteDialog(
            title = "Add Adult Website",
            subtitle = "Add an extra website on top of the built-in 930,000+ adult site list.",
            placeholder = "example.com",
            onDismiss = { showAddAdultSiteDialog = false },
            onSubmit = { domain ->
                showAddAdultSiteDialog = false
                confirmBeforeGuardedAdd(
                    "Block $domain?",
                    "This blocks $domain in your browsers and app links.",
                    "Block",
                ) {
                    onAddWebsite(domain)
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

    // --- Main Screen ---
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(FocusColors.Canvas)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 156.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Clean Non-Technical Header
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Blocklist",
                        style = MaterialTheme.typography.headlineSmall,
                        color = FocusColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Block apps, websites, and web browsers",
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
            item(key = "feedback") {
                ShadcnCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = FocusColors.Emerald.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Text(
                        text = uiState.feedbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = FocusColors.Emerald,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // CARD 0: Quick Pick (standalone: adds both app and website rules at once)
        item(key = "card_quick_pick") {
            val unblockedSocials = remember(blockedPresetTargets) {
                DefaultBlockRules.popularApps
                    .filter { it.isSocialFeed && it.canonicalKey !in blockedPresetTargets }
                    .map { it.displayName }
            }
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
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Quick Pick",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Adds both the app and its website in one tap",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        StatusPill(
                            text = "${blockedPresetTargets.size}/${DefaultBlockRules.popularApps.size}",
                            accentColor = if (blockedPresetTargets.isNotEmpty()) FocusColors.Rose else FocusColors.TextMuted,
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (preset in DefaultBlockRules.popularApps) {
                            val existing = blockedPresetTargets[preset.canonicalKey]
                            PopularAppChip(
                                preset = preset,
                                isBlocked = existing != null,
                                isStrictLockEnabled = uiState.isStrictLockEnabled,
                                onClick = {
                                    if (existing == null) {
                                        confirmBeforeGuardedAdd(
                                            "Block ${preset.displayName}?",
                                            "This adds ${preset.displayName} to both Blocked Apps and Blocked Websites.",
                                            "Block",
                                        ) {
                                            onAddUninstalledApp(preset.displayName)
                                        }
                                    } else {
                                        onRequestDeleteTarget(existing, uiState.isStrictLockEnabled)
                                    }
                                },
                            )
                        }
                    }

                    if (unblockedSocials.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                confirmBeforeGuardedAdd(
                                    "Block ${unblockedSocials.size} social apps?",
                                    "This adds ${unblockedSocials.joinToString(", ")} to both Blocked Apps and Blocked Websites.",
                                    "Block all",
                                ) {
                                    onAddPopularAppsBatch(unblockedSocials)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, FocusColors.Rose.copy(alpha = 0.55f)),
                        ) {
                            Text(
                                text = "Block All Social Feeds (${unblockedSocials.size})",
                                color = FocusColors.Rose,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // CARD 1: Blocked Apps
        item(key = "card_apps") {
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
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Blocked Apps",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Blocks opening the app, reinstalling it, and its website",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        StatusPill(
                            text = "${uiState.uninstalledApps.size} blocked",
                            accentColor = if (uiState.uninstalledApps.isNotEmpty()) FocusColors.Rose else FocusColors.TextMuted,
                        )
                    }

                    // Two clean on-demand action buttons (no constant text box)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (installedApps.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showPickInstalledAppDialog = true },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.6f)),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = FocusColors.Indigo,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text(
                                    text = "Pick App",
                                    color = FocusColors.Indigo,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showAddAppByNameDialog = true },
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = FocusColors.TextPrimary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(
                                text = "Add by Name",
                                color = FocusColors.TextPrimary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    // Virtualized collapsible tray for blocked apps list
                    CollapsibleListTrayHeader(
                        label = if (uiState.uninstalledApps.isEmpty()) {
                            "No apps blocked yet"
                        } else {
                            "Blocked Apps (${uiState.uninstalledApps.size})"
                        },
                        expanded = appsListExpanded,
                        enabled = uiState.uninstalledApps.isNotEmpty(),
                        onClick = { appsListExpanded = !appsListExpanded },
                    )

                    AnimatedVisibility(visible = appsListExpanded && uiState.uninstalledApps.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (target in uiState.uninstalledApps) {
                                val derived = remember(target.value) {
                                    DefaultBlockRules.deriveDomainsForAppName(target.value).take(2).joinToString(", ")
                                }
                                BlockedTargetRow(
                                    title = target.value,
                                    subtitle = if (derived.isNotBlank()) "App + Play Store + $derived" else "App + Play Store",
                                    isStrictLockEnabled = uiState.isStrictLockEnabled,
                                    onDelete = { onRequestDeleteTarget(target, uiState.isStrictLockEnabled) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // CARD 2: Blocked Websites
        item(key = "card_websites") {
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
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Blocked Websites",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Blocked in your browsers and app links. Tap Rewire to cut back gradually.",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        StatusPill(
                            text = "${uiState.websites.size} blocked",
                            accentColor = if (uiState.websites.isNotEmpty()) FocusColors.Rose else FocusColors.TextMuted,
                        )
                    }

                    OutlinedButton(
                        onClick = { showAddWebsiteDialog = true },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.6f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = FocusColors.Indigo,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "Add Website",
                            color = FocusColors.Indigo,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    CollapsibleListTrayHeader(
                        label = if (uiState.websites.isEmpty()) {
                            "No websites blocked yet"
                        } else {
                            "Blocked Websites (${uiState.websites.size})"
                        },
                        expanded = websitesListExpanded,
                        enabled = uiState.websites.isNotEmpty(),
                        onClick = { websitesListExpanded = !websitesListExpanded },
                    )

                    AnimatedVisibility(visible = websitesListExpanded && uiState.websites.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (target in uiState.websites) {
                                val rewirePhase = uiState.rewireDomainPhases[target.value.trim().lowercase()]
                                BlockedTargetRow(
                                    title = target.value,
                                    subtitle = if (rewirePhase != null) {
                                        "Rewire Mode (Step $rewirePhase of 4)"
                                    } else {
                                        "Browsers and app links"
                                    },
                                    isStrictLockEnabled = uiState.isStrictLockEnabled,
                                    rewirePhase = rewirePhase,
                                    onToggleRewire = {
                                        val enabling = rewirePhase == null
                                        if (enabling) {
                                            confirmBeforeGuardedAdd(
                                                "Turn on Rewire Mode for ${target.value}?",
                                                "This starts a 4-step gradual cutback for ${target.value}.",
                                                "Turn on",
                                            ) {
                                                onToggleRewireDomain(target.value, true, false)
                                            }
                                        } else {
                                            onToggleRewireDomain(
                                                target.value,
                                                false,
                                                uiState.isStrictLockEnabled,
                                            )
                                        }
                                    },
                                    onDelete = { onRequestDeleteTarget(target, uiState.isStrictLockEnabled) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // CARD 3: Adult Content (Standalone Card)
        item(key = "card_adult") {
            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (uiState.isAdultContentBlockEnabled) {
                    FocusColors.Rose.copy(alpha = 0.5f)
                } else {
                    FocusColors.HairlineBorder
                },
                contentPadding = PaddingValues(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                text = "Adult Content Filter",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Built-in list blocking 930,000+ adult websites",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        Switch(
                            checked = uiState.isAdultContentBlockEnabled,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    confirmBeforeGuardedAdd(
                                        "Turn on Adult Content Filter?",
                                        "This blocks 930,000+ adult websites across your browsers.",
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

                    OutlinedButton(
                        onClick = { showAddAdultSiteDialog = true },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.HairlineBorder),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = FocusColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "Add Extra Adult Site",
                            color = FocusColors.TextPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // CARD 4: Protected Browsers (Standalone Card with Collapsible Browser List Tray)
        item(key = "card_browsers") {
            val detectedPkgSet = remember(uiState.detectedBrowsers) {
                uiState.detectedBrowsers.map { it.packageName }.toSet()
            }
            val extraMonitoredPkgs = remember(uiState.customBrowserPackages, detectedPkgSet) {
                uiState.customBrowserPackages.filter { it !in detectedPkgSet }.sorted()
            }
            val totalBrowsersCount = uiState.detectedBrowsers.size + extraMonitoredPkgs.size

            ShadcnCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (uiState.blockUnsupportedBrowsers) {
                    FocusColors.Emerald.copy(alpha = 0.5f)
                } else {
                    FocusColors.HairlineBorder
                },
                contentPadding = PaddingValues(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                text = "Web Browsers",
                                style = MaterialTheme.typography.titleMedium,
                                color = FocusColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Block other browsers so blocked sites stay blocked",
                                style = MaterialTheme.typography.labelSmall,
                                color = FocusColors.TextSecondary,
                            )
                        }
                        Switch(
                            checked = uiState.blockUnsupportedBrowsers,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    confirmBeforeGuardedAdd(
                                        "Block other browsers?",
                                        "Browsers not on your list will be blocked so websites cannot slip through.",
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

                    if (installedApps.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showAddAppBrowserDialog = true },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.55f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = FocusColors.Indigo,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Add Another Browser",
                                color = FocusColors.Indigo,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    CollapsibleListTrayHeader(
                        label = "Installed Browsers ($totalBrowsersCount)",
                        expanded = browsersListExpanded,
                        enabled = totalBrowsersCount > 0,
                        onClick = { browsersListExpanded = !browsersListExpanded },
                    )

                    AnimatedVisibility(visible = browsersListExpanded && totalBrowsersCount > 0) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (browser in uiState.detectedBrowsers) {
                                val isMonitored = browser.isBuiltInSupported ||
                                    browser.packageName in uiState.customBrowserPackages
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(FocusColors.SurfaceElevated)
                                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = if (isMonitored) FocusColors.Emerald else FocusColors.Amber,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = browser.appName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = FocusColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = if (browser.isBuiltInSupported) {
                                                "Covered automatically"
                                            } else if (isMonitored) {
                                                "Added browser"
                                            } else {
                                                "Not covered"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = FocusColors.TextSecondary,
                                        )
                                    }
                                    if (browser.isBuiltInSupported) {
                                        StatusPill(
                                            text = "Covered",
                                            accentColor = FocusColors.Emerald,
                                        )
                                    } else if (isMonitored) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            StatusPill(
                                                text = "Covered",
                                                accentColor = FocusColors.Emerald,
                                            )
                                            IconButton(
                                                onClick = {
                                                    onRequestRemoveCustomBrowser(
                                                        browser.packageName,
                                                        browser.appName,
                                                        uiState.isStrictLockEnabled,
                                                    )
                                                },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(
                                                    imageVector = if (uiState.isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove browser",
                                                    tint = if (uiState.isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                confirmBeforeGuardedAdd(
                                                    "Cover ${browser.appName}?",
                                                    "Sentinel will block listed websites inside ${browser.appName}.",
                                                    "Cover",
                                                ) {
                                                    onAddCustomBrowser(browser.packageName, browser.appName)
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.65f)),
                                        ) {
                                            Text(
                                                text = "Cover",
                                                color = FocusColors.Indigo,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }

                            for (pkg in extraMonitoredPkgs) {
                                val label = installedApps.firstOrNull { it.first == pkg }?.second ?: pkg
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(FocusColors.SurfaceElevated)
                                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = FocusColors.Emerald,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = FocusColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "Added browser",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = FocusColors.TextSecondary,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            onRequestRemoveCustomBrowser(pkg, label, uiState.isStrictLockEnabled)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                                            contentDescription = "Remove browser",
                                            tint = if (uiState.isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleListTrayHeader(
    label: String,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FocusColors.SurfaceElevated)
            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) FocusColors.TextPrimary else FocusColors.TextMuted,
            fontWeight = FontWeight.SemiBold,
        )
        if (enabled) {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse list" else "Expand list",
                tint = FocusColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AddAppByNameDialog(
    onDismiss: () -> Unit,
    onSubmitAppName: (String) -> Unit,
) {
    var nameInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        title = {
            Text(
                text = "Block App by Name",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Type an app name to block it even if it is not installed yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text("App name (e.g. Threads)", color = FocusColors.TextMuted) },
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
            }
        },
        confirmButton = {
            if (nameInput.trim().isNotEmpty()) {
                TextButton(onClick = { onSubmitAppName(nameInput.trim()) }) {
                    Text("Submit", color = FocusColors.Rose, fontWeight = FontWeight.Bold)
                }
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
private fun AddWebsiteDialog(
    title: String,
    subtitle: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var domainInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.SurfaceCard,
        title = {
            Text(
                text = title,
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = FocusColors.TextSecondary,
                )
                OutlinedTextField(
                    value = domainInput,
                    onValueChange = { domainInput = it },
                    placeholder = { Text(placeholder, color = FocusColors.TextMuted) },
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
            }
        },
        confirmButton = {
            if (domainInput.trim().isNotEmpty()) {
                TextButton(onClick = { onSubmit(domainInput.trim()) }) {
                    Text("Submit", color = FocusColors.Rose, fontWeight = FontWeight.Bold)
                }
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
                text = "Pick an App to Block",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pick any app on your phone to block opening it, reinstalling it, and visiting its website.",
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
                text = "Add a Browser",
                color = FocusColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pick any browser or app that opens web links so Sentinel can block listed sites inside it.",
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
    val bgColor = if (isBlocked) FocusColors.Rose.copy(alpha = 0.18f) else FocusColors.SurfaceElevated
    val borderColor = if (isBlocked) FocusColors.Rose.copy(alpha = 0.7f) else FocusColors.HairlineBorder
    val contentColor = if (isBlocked) FocusColors.Rose else FocusColors.TextPrimary

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FocusColors.SurfaceElevated)
            .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Block,
            contentDescription = null,
            tint = if (rewirePhase != null) FocusColors.Indigo else FocusColors.Rose,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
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
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = if (isStrictLockEnabled) Icons.Default.Lock else Icons.Default.DeleteOutline,
                contentDescription = "Remove block",
                tint = if (isStrictLockEnabled) FocusColors.Amber else FocusColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
