package com.androidblocker.serious.ui.apps

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.androidblocker.serious.core.data.model.AppLimit
import com.androidblocker.serious.core.data.repository.BlocklistRepository
import com.androidblocker.serious.core.data.repository.SettingsRepository
import com.androidblocker.serious.util.InstalledAppInfo
import com.androidblocker.serious.util.InstalledAppsProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class AppRowItem(
    val app: InstalledAppInfo,
    val limit: AppLimit?,
)

@Immutable
data class AppsUiState(
    val searchQuery: String = "",
    val isLoading: Boolean = true,
    val apps: List<AppRowItem> = emptyList(),
    val isStrictLockEnabled: Boolean = false,
)

class AppsViewModel(
    private val blocklistRepository: BlocklistRepository,
    settingsRepository: SettingsRepository,
    private val installedAppsProvider: InstalledAppsProvider,
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val loadingFlow = MutableStateFlow(true)

    val uiState: StateFlow<AppsUiState> = combine(
        searchQueryFlow,
        loadingFlow,
        installedAppsFlow,
        blocklistRepository.observeAppLimits(),
        settingsRepository.settings,
    ) { query, isLoading, installed, limits, settings ->
        val limitsByPkg = limits.associateBy { it.packageName }
        val filtered = installed
            .filter { app ->
                query.isBlank() ||
                    app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
            .map { app -> AppRowItem(app = app, limit = limitsByPkg[app.packageName]) }
            .sortedWith(
                compareByDescending<AppRowItem> { it.limit != null }
                    .thenBy { it.app.appName.lowercase() },
            )

        AppsUiState(
            searchQuery = query,
            isLoading = isLoading,
            apps = filtered,
            isStrictLockEnabled = settings.isEffectiveStrictLockActive(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppsUiState(),
    )

    init {
        viewModelScope.launch {
            installedAppsFlow.value = installedAppsProvider.loadLaunchableApps()
            loadingFlow.value = false
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun saveAppLimit(packageName: String, appName: String, dailyLimitMinutes: Int) {
        viewModelScope.launch {
            blocklistRepository.setAppLimit(
                packageName = packageName,
                appName = appName,
                dailyLimitMinutes = dailyLimitMinutes,
            )
        }
    }

    fun removeAppLimit(packageName: String) {
        viewModelScope.launch {
            blocklistRepository.deleteAppLimit(packageName)
        }
    }

    class Factory(
        private val blocklistRepository: BlocklistRepository,
        private val settingsRepository: SettingsRepository,
        private val installedAppsProvider: InstalledAppsProvider,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppsViewModel(blocklistRepository, settingsRepository, installedAppsProvider) as T
        }
    }
}
