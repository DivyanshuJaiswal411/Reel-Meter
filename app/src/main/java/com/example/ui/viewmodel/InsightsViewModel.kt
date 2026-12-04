package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.preferences.UserPreferences
import com.example.data.repository.ReelMeterRepository
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.analytics.GeneratedInsight
import com.example.domain.analytics.InsightCategory
import com.example.domain.analytics.InsightEngine
import com.example.domain.analytics.InsightsReport
import com.example.domain.analytics.TelemetryCoverageStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class InsightsOperationalState {
    LOADING,
    READY,
    INSUFFICIENT_DATA,
    PERMISSION_REQUIRED,
    TRACKING_PAUSED,
    INSTAGRAM_NOT_INSTALLED,
    ERROR
}

data class InsightsUiState(
    val operationalState: InsightsOperationalState = InsightsOperationalState.LOADING,
    val selectedFilter: InsightFilter = InsightFilter.ALL,
    val preferences: UserPreferences = UserPreferences(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val trackingState: TrackingEngineState = TrackingEngineState(),
    val report: InsightsReport? = null,
    val filteredInsights: List<GeneratedInsight> = emptyList(),
    val isSyncing: Boolean = false,
    val lastSyncLabel: String = "Not synced",
    val errorMessage: String? = null,
    val bannerMessage: String? = null
) {
    val trackingStatus: TrackingStatus
        get() = ReelTrackingEngine.resolveTrackingStatus(
            isInstagramInstalled = trackingState.isInstagramInstalled,
            isTrackingPaused = preferences.trackingPaused || trackingState.isTrackingPaused,
            usageAccessGranted = permissions.usageAccessGranted,
            accessibilityEnabled = permissions.accessibilityEnabled,
            usedFallbackAggregate = trackingState.usedFallbackAggregate
        )

    companion object {
        fun buildState(
            filter: InsightFilter,
            prefs: UserPreferences,
            permissions: PermissionSnapshot,
            trackingState: TrackingEngineState,
            allDaily: List<DailyTelemetryEntity>,
            allHourly: List<HourlyUsageEntity>,
            sessions: List<ScrollSessionEntity>,
            lastSyncLabel: String,
            isSyncing: Boolean = false,
            bannerMessage: String? = null,
            nowMillis: Long = System.currentTimeMillis()
        ): InsightsUiState {
            val effectiveTracking = trackingState.copy(
                usageAccessGranted = permissions.usageAccessGranted,
                accessibilityEnabled = permissions.accessibilityEnabled,
                isTrackingPaused = prefs.trackingPaused || trackingState.isTrackingPaused
            )

            val sevenDaySummary = AnalyticsCalculator.summarize(
                range = AnalyticsRange.SEVEN_DAYS,
                dailyRows = allDaily,
                hourlyRows = allHourly,
                sessionRows = sessions,
                trackingState = effectiveTracking,
                nowMillis = nowMillis
            )

            val wow = AnalyticsCalculator.computeWeekOverWeek(
                dailyRows = allDaily,
                nowMillis = nowMillis
            )

            val report = InsightEngine.generate(
                sevenDaySummary = sevenDaySummary,
                weekComparison = wow,
                allDailyRows = allDaily,
                trackingState = effectiveTracking,
                preferences = prefs,
                nowMillis = nowMillis
            )

            val filtered = when (filter) {
                InsightFilter.ALL -> report.insights
                InsightFilter.CIRCADIAN -> report.insights.filter {
                    it.category == InsightCategory.CIRCADIAN || it.category == InsightCategory.COVERAGE
                }
                InsightFilter.HABITS -> report.insights.filter {
                    it.category == InsightCategory.HABITS || it.category == InsightCategory.COVERAGE
                }
                InsightFilter.WINS -> report.insights.filter {
                    it.category == InsightCategory.WINS || it.category == InsightCategory.COVERAGE
                }
            }

            val opState = when {
                sevenDaySummary.coverageStatus == TelemetryCoverageStatus.INSTAGRAM_NOT_INSTALLED ->
                    InsightsOperationalState.INSTAGRAM_NOT_INSTALLED
                sevenDaySummary.coverageStatus == TelemetryCoverageStatus.PERMISSION_REQUIRED ->
                    InsightsOperationalState.PERMISSION_REQUIRED
                sevenDaySummary.coverageStatus == TelemetryCoverageStatus.TRACKING_PAUSED ->
                    InsightsOperationalState.TRACKING_PAUSED
                !sevenDaySummary.hasData ->
                    InsightsOperationalState.INSUFFICIENT_DATA
                else -> InsightsOperationalState.READY
            }

            return InsightsUiState(
                operationalState = opState,
                selectedFilter = filter,
                preferences = prefs,
                permissions = permissions,
                trackingState = effectiveTracking,
                report = report,
                filteredInsights = filtered,
                isSyncing = isSyncing,
                lastSyncLabel = lastSyncLabel,
                bannerMessage = bannerMessage
            )
        }
    }
}

class InsightsViewModel(
    private val appContext: Context,
    private val repository: ReelMeterRepository
) : ViewModel() {

    private val selectedFilterFlow = MutableStateFlow(InsightFilter.ALL)
    private val permissionsFlow = MutableStateFlow(PermissionStatusHelper.getSnapshot(appContext))

    private val _uiState = MutableStateFlow(InsightsUiState())
    val uiState: StateFlow<InsightsUiState> = _uiState.asStateFlow()

    init {
        observeTelemetry()
    }

    private fun observeTelemetry() {
        viewModelScope.launch {
            val dataBundle = combine(
                repository.preferences.preferencesFlow,
                repository.allDailyTelemetry,
                repository.allHourlyUsage,
                repository.scrollSessions
            ) { prefs, daily, hourly, sessions ->
                InsightsBundle(prefs, daily, hourly, sessions)
            }

            combine(
                dataBundle,
                selectedFilterFlow,
                permissionsFlow,
                repository.trackingState,
                repository.lastSyncLabel
            ) { data, filter, perms, tracking, syncLabel ->
                InsightsUiState.buildState(
                    filter = filter,
                    prefs = data.prefs,
                    permissions = perms,
                    trackingState = tracking,
                    allDaily = data.daily,
                    allHourly = data.hourly,
                    sessions = data.sessions,
                    lastSyncLabel = syncLabel,
                    isSyncing = _uiState.value.isSyncing,
                    bannerMessage = _uiState.value.bannerMessage
                )
            }
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            operationalState = InsightsOperationalState.ERROR,
                            errorMessage = err.localizedMessage ?: "Failed to generate insights"
                        )
                    }
                }
                .collect { next ->
                    _uiState.value = next
                }
        }
    }

    private data class InsightsBundle(
        val prefs: UserPreferences,
        val daily: List<DailyTelemetryEntity>,
        val hourly: List<HourlyUsageEntity>,
        val sessions: List<ScrollSessionEntity>
    )

    fun refreshPermissions(syncEngine: Boolean = true) {
        permissionsFlow.value = PermissionStatusHelper.getSnapshot(appContext)
        if (syncEngine) {
            viewModelScope.launch { repository.refreshTrackingStatus() }
        }
    }

    fun selectFilter(filter: InsightFilter) {
        selectedFilterFlow.value = filter
    }

    fun syncTelemetry() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            val outcome = repository.syncLiveTelemetry()
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    lastSyncLabel = if (outcome.syncedFromSystem) "Just now" else outcome.trackingStatus.label,
                    bannerMessage = outcome.message
                )
            }
        }
    }

    fun toggleSleepGuard() {
        val prefs = _uiState.value.preferences
        val next = !prefs.sleepGuardEnabled
        viewModelScope.launch {
            repository.preferences.setSleepGuard(next, prefs.sleepGuardStartHour, prefs.sleepGuardEndHour)
            _uiState.update {
                it.copy(
                    bannerMessage = if (next) {
                        "Sleep-Guard Friction active from ${formatHour24(prefs.sleepGuardStartHour)}"
                    } else {
                        "Sleep-Guard Friction disabled"
                    }
                )
            }
        }
    }

    fun toggleSoftFriction() {
        val prefs = _uiState.value.preferences
        val next = !prefs.softFrictionEnabled
        viewModelScope.launch {
            repository.preferences.setSoftFriction(next)
            _uiState.update {
                it.copy(
                    bannerMessage = if (next) {
                        "Mindful Pause armed (${prefs.breathingDelaySeconds.toInt()}s delay)"
                    } else {
                        "Mindful Pause paused"
                    }
                )
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val app = context.applicationContext as Application
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return InsightsViewModel(app, ReelMeterRepository.getInstance(app)) as T
                }
            }
        }
    }
}
