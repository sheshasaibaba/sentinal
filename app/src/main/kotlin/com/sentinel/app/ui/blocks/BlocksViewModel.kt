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
import com.sentinel.app.core.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val feedbackMessage: String? = null,
)

class BlocksViewModel(
    private val appContext: Context,
    private val blocklistRepository: BlocklistRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val feedbackFlow = MutableStateFlow<String?>(null)
    private val detectedBrowsersFlow = MutableStateFlow<List<DetectedBrowserInfo>>(emptyList())

    init {
        refreshInstalledBrowsers()
    }

    val uiState: StateFlow<BlocksUiState> = combine(
        blocklistRepository.observeBlockedTargets(BlockedTargetType.UNINSTALLED_APP),
        blocklistRepository.observeBlockedTargets(BlockedTargetType.WEBSITE),
        settingsRepository.settings,
        detectedBrowsersFlow,
        feedbackFlow,
    ) { apps, sites, settings, browsers, feedback ->
        BlocksUiState(
            uninstalledApps = apps,
            websites = sites,
            detectedBrowsers = browsers,
            customBrowserPackages = settings.customBrowserPackages,
            blockUnsupportedBrowsers = settings.blockUnsupportedBrowsers,
            isAdultContentBlockEnabled = settings.isAdultContentBlockEnabled,
            isStrictLockEnabled = settings.isEffectiveStrictLockActive(),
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
            val ok = blocklistRepository.addBlockedTarget(name, BlockedTargetType.UNINSTALLED_APP)
            feedbackFlow.value = if (ok) {
                "Blocked \"$name\" across app launch, Play Store & web."
            } else {
                "\"$name\" is already blocked or invalid."
            }
        }
    }

    fun addUninstalledAppsBatch(names: List<String>) {
        viewModelScope.launch {
            var addedCount = 0
            for (name in names) {
                if (blocklistRepository.addBlockedTarget(name, BlockedTargetType.UNINSTALLED_APP)) {
                    addedCount++
                }
            }
            feedbackFlow.value = if (addedCount > 0) {
                "Blocked $addedCount popular apps across Play Store, app launch & web."
            } else {
                "All selected social media apps are already blocked."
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
            feedbackFlow.value = "Now monitoring \"$label\" for blocked websites (no VPN needed)."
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
                "Unsupported browsers will now be blocked automatically."
            } else {
                "Unsupported browser blocking disabled."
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

    fun clearFeedback() {
        feedbackFlow.value = null
    }

    class Factory(
        private val appContext: Context,
        private val blocklistRepository: BlocklistRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BlocksViewModel(appContext, blocklistRepository, settingsRepository) as T
        }
    }
}
