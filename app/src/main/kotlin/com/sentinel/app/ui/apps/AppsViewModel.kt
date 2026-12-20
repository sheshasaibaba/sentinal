package com.sentinel.app.ui.apps

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.util.InstalledAppInfo
import com.sentinel.app.util.InstalledAppsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

enum class AppTimerChangePolicy {
    ALLOW_DIRECT,
    WARN_IRREVERSIBLE_TIGHTEN,
    REQUIRE_GAUNTLET,
}

/**
 * Determines how a daily app timer edit should be handled:
 * - Strict Lock OFF: always allow directly.
 * - Strict Lock ON + increasing an existing limit: require the Unlock Gauntlet.
 * - Strict Lock ON + decreasing an existing limit (or setting a new limit on an unlimited app):
 *   allow without the Gauntlet, but require an explicit confirmation warning that raising it
 *   back up later will require the Gauntlet.
 */
fun evaluateAppTimerChange(
    existingLimitMinutes: Int?,
    newLimitMinutes: Int,
    isStrictLockEnabled: Boolean,
): AppTimerChangePolicy {
    if (!isStrictLockEnabled) return AppTimerChangePolicy.ALLOW_DIRECT
    if (existingLimitMinutes == null) return AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN
    return when {
        newLimitMinutes > existingLimitMinutes -> AppTimerChangePolicy.REQUIRE_GAUNTLET
        newLimitMinutes < existingLimitMinutes -> AppTimerChangePolicy.WARN_IRREVERSIBLE_TIGHTEN
        else -> AppTimerChangePolicy.ALLOW_DIRECT
    }
}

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
                    .thenBy { it.app.appName.lowercase(Locale.ROOT) },
            )

        AppsUiState(
            searchQuery = query,
            isLoading = isLoading,
            apps = filtered,
            isStrictLockEnabled = settings.isEffectiveStrictLockActive(),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppsUiState(),
        )

    init {
        refreshInstalledApps(forceRefresh = false)
    }

    fun refreshInstalledApps(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            installedAppsFlow.value = installedAppsProvider.loadLaunchableApps(forceRefresh = forceRefresh)
            loadingFlow.value = false
        }
    }

    suspend fun loadAppIcon(packageName: String): ImageBitmap? =
        installedAppsProvider.loadAppIcon(packageName)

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
