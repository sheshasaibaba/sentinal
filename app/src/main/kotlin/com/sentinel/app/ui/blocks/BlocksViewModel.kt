package com.sentinel.app.ui.blocks

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sentinel.app.core.blocker.accessibility.DetectedBrowserInfo
import com.sentinel.app.core.blocker.accessibility.InstalledBrowserDetector
import com.sentinel.app.core.data.model.BlockedTarget
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.DefaultBlockRules
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.core.data.rewire.RewireSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class BlocksUiState(
    val uninstalledApps: List<BlockedTarget> = emptyList(),
    val websites: List<BlockedTarget> = emptyList(),
    val detectedBrowsers: List<DetectedBrowserInfo> = emptyList(),
    val customBrowserPackages: Set<String> = emptySet(),
    val blockUnsupportedBrowsers: Boolean = false,
    val isAdultContentBlockEnabled: Boolean = true,
    val isStrictLockEnabled: Boolean = false,
    val rewireDomainPhases: Map<String, Int> = emptyMap(),
    val feedbackMessage: String? = null,
)

class BlocksViewModel(
    private val appContext: Context,
    private val blocklistRepository: BlocklistRepository,
    private val rewireRepository: RewireRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val feedbackFlow = MutableStateFlow<String?>(null)
    private val detectedBrowsersFlow = MutableStateFlow<List<DetectedBrowserInfo>>(emptyList())

    init {
        refreshInstalledBrowsers()
        backfillMissingPresetWebsites()
    }

    private fun backfillMissingPresetWebsites() {
        viewModelScope.launch(Dispatchers.IO) {
            val apps = blocklistRepository.observeBlockedTargets(BlockedTargetType.UNINSTALLED_APP).first()
            val existingSites = blocklistRepository.observeBlockedTargets(BlockedTargetType.WEBSITE)
                .first()
                .map { DefaultBlockRules.normalizeDomainPattern(it.value) }
                .toSet()
            for (app in apps) {
                for (domain in DefaultBlockRules.primaryDomainsForAppName(app.value)) {
                    if (domain !in existingSites) {
                        blocklistRepository.addBlockedTarget(domain, BlockedTargetType.WEBSITE)
                    }
                }
            }
        }
    }

    val uiState: StateFlow<BlocksUiState> = combine(
        blocklistRepository.observeBlockedTargets(BlockedTargetType.UNINSTALLED_APP),
        blocklistRepository.observeBlockedTargets(BlockedTargetType.WEBSITE),
        settingsRepository.settings,
        detectedBrowsersFlow,
        rewireRepository.enabledSchedules,
        feedbackFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val apps = values[0] as List<BlockedTarget>
        @Suppress("UNCHECKED_CAST")
        val sites = values[1] as List<BlockedTarget>
        val settings = values[2] as com.sentinel.app.core.data.model.FocusShieldSettings
        @Suppress("UNCHECKED_CAST")
        val browsers = values[3] as List<DetectedBrowserInfo>
        @Suppress("UNCHECKED_CAST")
        val rewireSchedules = values[4] as List<RewireSchedule>
        val feedback = values[5] as String?
        val domainPhases = buildMap {
            for (s in rewireSchedules) {
                for (d in s.domains) {
                    put(d.trim().lowercase(), s.phase.level)
                }
            }
        }
        BlocksUiState(
            uninstalledApps = apps,
            websites = sites,
            detectedBrowsers = browsers,
            customBrowserPackages = settings.customBrowserPackages,
            blockUnsupportedBrowsers = settings.blockUnsupportedBrowsers,
            isAdultContentBlockEnabled = settings.isAdultContentBlockEnabled,
            isStrictLockEnabled = settings.isEffectiveStrictLockActive(),
            rewireDomainPhases = domainPhases,
            feedbackMessage = feedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BlocksUiState(),
    )

    fun refreshInstalledBrowsers() {
        viewModelScope.launch(Dispatchers.IO) {
            detectedBrowsersFlow.value = InstalledBrowserDetector.detectInstalledBrowsers(appContext)
        }
    }

    fun addUninstalledApp(name: String) {
        viewModelScope.launch {
            val appAdded = blocklistRepository.addBlockedTarget(name, BlockedTargetType.UNINSTALLED_APP)
            var siteAdded = false
            for (domain in DefaultBlockRules.primaryDomainsForAppName(name)) {
                if (blocklistRepository.addBlockedTarget(domain, BlockedTargetType.WEBSITE)) {
                    siteAdded = true
                }
            }
            feedbackFlow.value = if (appAdded || siteAdded) {
                "Blocked \"$name\" across app launch, Play Store, and web."
            } else {
                "\"$name\" is already blocked or invalid."
            }
        }
    }

    fun addUninstalledAppsBatch(names: List<String>) {
        viewModelScope.launch {
            var addedCount = 0
            for (name in names) {
                val appAdded = blocklistRepository.addBlockedTarget(name, BlockedTargetType.UNINSTALLED_APP)
                var siteAdded = false
                for (domain in DefaultBlockRules.primaryDomainsForAppName(name)) {
                    if (blocklistRepository.addBlockedTarget(domain, BlockedTargetType.WEBSITE)) {
                        siteAdded = true
                    }
                }
                if (appAdded || siteAdded) {
                    addedCount++
                }
            }
            feedbackFlow.value = if (addedCount > 0) {
                "Blocked $addedCount popular apps and their websites."
            } else {
                "All selected social apps are already blocked."
            }
        }
    }

    fun addWebsite(domain: String) {
        viewModelScope.launch {
            val ok = blocklistRepository.addBlockedTarget(domain, BlockedTargetType.WEBSITE)
            feedbackFlow.value = if (ok) {
                "Blocked \"$domain\" across all monitored browsers."
            } else {
                "Enter a valid domain (e.g. reddit.com or x.com)."
            }
        }
    }

    fun addCustomBrowser(packageName: String, label: String) {
        viewModelScope.launch {
            settingsRepository.addCustomBrowser(packageName)
            feedbackFlow.value = "Added \"$label\" to your covered browsers."
        }
    }

    fun removeCustomBrowser(packageName: String) {
        viewModelScope.launch {
            settingsRepository.removeCustomBrowser(packageName)
        }
    }

    fun setBlockUnsupportedBrowsers(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBlockUnsupportedBrowsers(enabled)
            feedbackFlow.value = if (enabled) {
                "Unlisted browsers will now be blocked."
            } else {
                "Unlisted browser blocking turned off."
            }
        }
    }

    fun setAdultContentBlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAdultContentBlockEnabled(enabled)
            feedbackFlow.value = if (enabled) {
                "Adult content blocking is on."
            } else {
                "Adult content blocking turned off."
            }
        }
    }

    fun deleteTarget(id: Long) {
        viewModelScope.launch {
            blocklistRepository.deleteBlockedTarget(id)
        }
    }

    fun enableRewireForDomain(domain: String) {
        viewModelScope.launch {
            rewireRepository.enableForDomain(domain)
            feedbackFlow.value = "Rewire Mode (Phase 1) enabled for \"$domain\"."
        }
    }

    fun disableRewireForDomain(domain: String) {
        viewModelScope.launch {
            rewireRepository.disableTarget(RewireRepository.domainTargetId(domain))
            feedbackFlow.value = "Switched \"$domain\" back to Hard Block."
        }
    }

    fun clearFeedback() {
        feedbackFlow.value = null
    }

    class Factory(
        private val appContext: Context,
        private val blocklistRepository: BlocklistRepository,
        private val rewireRepository: RewireRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BlocksViewModel(appContext, blocklistRepository, rewireRepository, settingsRepository) as T
        }
    }
}
