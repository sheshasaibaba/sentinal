package com.sentinel.app.ui.apps

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.core.data.rewire.RewireSchedule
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
    val rewireSchedule: RewireSchedule? = null,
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
    private val rewireRepository: RewireRepository,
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
        rewireRepository.enabledSchedules,
        settingsRepository.settings,
    ) { values ->
        val query = values[0] as String
        val isLoading = values[1] as Boolean
        @Suppress("UNCHECKED_CAST")
        val installed = values[2] as List<InstalledAppInfo>
        @Suppress("UNCHECKED_CAST")
        val limits = values[3] as List<AppLimit>
        @Suppress("UNCHECKED_CAST")
        val rewireSchedules = values[4] as List<RewireSchedule>
        val settings = values[5] as com.sentinel.app.core.data.model.FocusShieldSettings

        val limitsByPkg = limits.associateBy { it.packageName }
        val rewireByPkg = rewireSchedules.mapNotNull { s -> s.packageName?.let { it to s } }.toMap()
        val filtered = installed
            .filter { app ->
                query.isBlank() ||
                    app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
            .map { app ->
                AppRowItem(
                    app = app,
                    limit = limitsByPkg[app.packageName],
                    rewireSchedule = rewireByPkg[app.packageName],
                )
            }
            .sortedWith(
                compareByDescending<AppRowItem> { it.rewireSchedule != null || it.limit != null }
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

    fun enableRewireMode(packageName: String, appName: String) {
        viewModelScope.launch {
            rewireRepository.enableForApp(packageName = packageName, displayName = appName)
        }
    }

    fun disableRewireMode(packageName: String) {
        viewModelScope.launch {
            rewireRepository.disableTarget(RewireRepository.appTargetId(packageName))
        }
    }

    class Factory(
        private val blocklistRepository: BlocklistRepository,
        private val rewireRepository: RewireRepository,
        private val settingsRepository: SettingsRepository,
        private val installedAppsProvider: InstalledAppsProvider,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppsViewModel(
                blocklistRepository = blocklistRepository,
                rewireRepository = rewireRepository,
                settingsRepository = settingsRepository,
                installedAppsProvider = installedAppsProvider,
            ) as T
        }
    }
}
