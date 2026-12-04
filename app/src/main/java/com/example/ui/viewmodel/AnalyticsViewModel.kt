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
import com.example.domain.analytics.AnalyticsSummary
import com.example.domain.analytics.GeneratedInsight
import com.example.domain.analytics.InsightEngine
import com.example.domain.analytics.TelemetryCoverageStatus
import com.example.domain.analytics.WeekOverWeekComparison
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AnalyticsOperationalState {
    LOADING,
    READY,
    EMPTY,
    PERMISSION_REQUIRED,
    TRACKING_PAUSED,
    INSTAGRAM_NOT_INSTALLED,
    ERROR
}

data class AnalyticsUiState(
    val operationalState: AnalyticsOperationalState = AnalyticsOperationalState.LOADING,
    val selectedRange: AnalyticsRange = AnalyticsRange.SEVEN_DAYS,
    val selectedChartDayIndex: Int = 0,
    val preferences: UserPreferences = UserPreferences(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val trackingState: TrackingEngineState = TrackingEngineState(),
    val summary: AnalyticsSummary? = null,
    val weekComparison: WeekOverWeekComparison? = null,
    val featuredInsight: GeneratedInsight? = null,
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

    val selectedDay: DailyTelemetryEntity?
        get() = summary?.dailySeries?.getOrNull(selectedChartDayIndex)

    companion object {
        fun buildState(
            range: AnalyticsRange,
            selectedDayIndex: Int?,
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
        ): AnalyticsUiState {
            val effectiveTracking = trackingState.copy(
                usageAccessGranted = permissions.usageAccessGranted,
                accessibilityEnabled = permissions.accessibilityEnabled,
                isTrackingPaused = prefs.trackingPaused || trackingState.isTrackingPaused
            )

            val summary = AnalyticsCalculator.summarize(
                range = range,
                dailyRows = allDaily,
                hourlyRows = allHourly,
                sessionRows = sessions,
                trackingState = effectiveTracking,
                nowMillis = nowMillis
            )

            val sevenDaySummary = if (range == AnalyticsRange.SEVEN_DAYS) {
                summary
            } else {
                AnalyticsCalculator.summarize(
                    range = AnalyticsRange.SEVEN_DAYS,
                    dailyRows = allDaily,
                    hourlyRows = allHourly,
                    sessionRows = sessions,
                    trackingState = effectiveTracking,
                    nowMillis = nowMillis
                )
            }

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

            val featured = report.insights.firstOrNull { it.category != com.example.domain.analytics.InsightCategory.COVERAGE }
                ?: report.insights.firstOrNull()

            val seriesLastIdx = (summary.dailySeries.size - 1).coerceAtLeast(0)
            val resolvedIndex = (selectedDayIndex ?: seriesLastIdx).coerceIn(0, seriesLastIdx)

            val opState = when (summary.coverageStatus) {
                TelemetryCoverageStatus.INSTAGRAM_NOT_INSTALLED -> AnalyticsOperationalState.INSTAGRAM_NOT_INSTALLED
                TelemetryCoverageStatus.PERMISSION_REQUIRED -> AnalyticsOperationalState.PERMISSION_REQUIRED
                TelemetryCoverageStatus.TRACKING_PAUSED -> AnalyticsOperationalState.TRACKING_PAUSED
                TelemetryCoverageStatus.EMPTY -> AnalyticsOperationalState.EMPTY
                TelemetryCoverageStatus.PARTIAL,
                TelemetryCoverageStatus.COMPLETE -> AnalyticsOperationalState.READY
            }

            return AnalyticsUiState(
                operationalState = opState,
                selectedRange = range,
                selectedChartDayIndex = resolvedIndex,
                preferences = prefs,
                permissions = permissions,
                trackingState = effectiveTracking,
                summary = summary,
                weekComparison = wow,
                featuredInsight = featured,
                isSyncing = isSyncing,
                lastSyncLabel = lastSyncLabel,
                bannerMessage = bannerMessage
            )
        }
    }
}

class AnalyticsViewModel(
    private val appContext: Context,
    private val repository: ReelMeterRepository
) : ViewModel() {

    private val selectedRangeFlow = MutableStateFlow(AnalyticsRange.SEVEN_DAYS)
    private val selectedDayIndexFlow = MutableStateFlow<Int?>(null)
    private val permissionsFlow = MutableStateFlow(PermissionStatusHelper.getSnapshot(appContext))

    private val _uiState = MutableStateFlow(AnalyticsUiState())
    val uiState: StateFlow<AnalyticsUiState> = _uiState.asStateFlow()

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
                AnalyticsBundle(prefs, daily, hourly, sessions)
            }

            val selectionBundle = combine(
                selectedRangeFlow,
                selectedDayIndexFlow,
                permissionsFlow,
                repository.trackingState,
                repository.lastSyncLabel
            ) { range, dayIdx, perms, tracking, syncLabel ->
                SelectionBundle(range, dayIdx, perms, tracking, syncLabel)
            }

            combine(dataBundle, selectionBundle) { data, sel ->
                AnalyticsUiState.buildState(
                    range = sel.range,
                    selectedDayIndex = sel.selectedDayIndex,
                    prefs = data.prefs,
                    permissions = sel.permissions,
                    trackingState = sel.trackingState,
                    allDaily = data.daily,
                    allHourly = data.hourly,
                    sessions = data.sessions,
                    lastSyncLabel = sel.syncLabel,
                    isSyncing = _uiState.value.isSyncing,
                    bannerMessage = _uiState.value.bannerMessage
                )
            }
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            operationalState = AnalyticsOperationalState.ERROR,
                            errorMessage = err.localizedMessage ?: "Failed to load analytics"
                        )
                    }
                }
                .collect { next ->
                    _uiState.value = next
                }
        }
    }

    private data class AnalyticsBundle(
        val prefs: UserPreferences,
        val daily: List<DailyTelemetryEntity>,
        val hourly: List<HourlyUsageEntity>,
        val sessions: List<ScrollSessionEntity>
    )

    private data class SelectionBundle(
        val range: AnalyticsRange,
        val selectedDayIndex: Int?,
        val permissions: PermissionSnapshot,
        val trackingState: TrackingEngineState,
        val syncLabel: String
    )

    fun refreshPermissions(syncEngine: Boolean = true) {
        permissionsFlow.value = PermissionStatusHelper.getSnapshot(appContext)
        if (syncEngine) {
            viewModelScope.launch { repository.refreshTrackingStatus() }
        }
    }

    fun selectRange(range: AnalyticsRange) {
        selectedDayIndexFlow.value = null
        selectedRangeFlow.value = range
    }

    fun selectChartDay(index: Int) {
        selectedDayIndexFlow.value = index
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

    fun enableSleepGuard() {
        viewModelScope.launch {
            val startHour = _uiState.value.preferences.sleepGuardStartHour
            val endHour = _uiState.value.preferences.sleepGuardEndHour
            repository.preferences.setSleepGuard(true, startHour, endHour)
            _uiState.update {
                it.copy(bannerMessage = "Sleep-Guard Friction active from ${formatHour24(startHour)}")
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
                    return AnalyticsViewModel(app, ReelMeterRepository.getInstance(app)) as T
                }
            }
        }
    }
}
