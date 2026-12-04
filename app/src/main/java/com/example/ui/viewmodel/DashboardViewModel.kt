package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.estimatedReelMinutes
import com.example.data.local.resolvedAccuracyTier
import com.example.data.preferences.UserPreferences
import com.example.data.repository.ReelMeterRepository
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.analytics.AnalyticsSummary
import com.example.domain.analytics.OpportunityCostCalculator
import com.example.domain.analytics.OpportunityCostResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class DashboardOperationalState {
    LOADING,
    READY,
    EMPTY,
    PERMISSION_REQUIRED,
    TRACKING_PAUSED,
    INSTAGRAM_NOT_INSTALLED,
    ERROR
}

data class DashboardUiState(
    val operationalState: DashboardOperationalState = DashboardOperationalState.LOADING,
    val preferences: UserPreferences = UserPreferences(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val trackingState: TrackingEngineState = TrackingEngineState(),
    val todayDateKey: String = TelemetryDateUtils.todayDateKey(),
    val today: DailyTelemetryEntity? = null,
    val sevenDaySummary: AnalyticsSummary? = null,
    val todayOpportunityCost: OpportunityCostResult? = null,
    val todayVsYesterdayForegroundPercent: Int? = null,
    val isSyncing: Boolean = false,
    val lastSyncLabel: String = "Not synced",
    val errorMessage: String? = null,
    val bannerMessage: String? = null
) {
    val todayReels: Int get() = today?.effectiveReelCount() ?: 0
    val todayReelsDetected: Int get() = today?.reelsDetected ?: 0
    val todayReelsEstimated: Int get() = today?.reelsEstimated ?: 0
    val todayAccessibilityReels: Int
        get() = maxOf(today?.accessibilityEstimatedReels ?: 0, trackingState.accessibilityEstimatedReelsToday)
    val todaySuppressedScrolls: Int
        get() = maxOf(today?.suppressedScrollEvents ?: 0, trackingState.suppressedScrollSignalsObserved)
    val todayConfidencePercent: Int
        get() = when {
            (today?.detectionConfidencePercent ?: 0) > 0 -> today!!.detectionConfidencePercent
            trackingState.dailyConfidencePercent > 0 -> trackingState.dailyConfidencePercent
            today?.resolvedAccuracyTier() == TelemetryAccuracyTier.MANUAL_LOG -> 100
            today?.resolvedAccuracyTier() == TelemetryAccuracyTier.SIGNAL_ASSISTED -> 75
            today?.resolvedAccuracyTier() == TelemetryAccuracyTier.USAGE_ESTIMATE -> 55
            else -> 0
        }
    val todayForegroundMinutes: Int get() = today?.effectiveInstagramMinutes() ?: 0
    val todayEstimatedReelMinutes: Int get() = today?.estimatedReelMinutes() ?: 0
    val todaySessions: Int get() = today?.sessionsCount ?: 0
    val todayLongestSessionMin: Int get() = (today?.longestSessionSeconds ?: 0) / 60
    val todayPeakTime: String get() = today?.peakTimeLabel?.takeIf { it.isNotBlank() } ?: "--"

    val trackingStatus: TrackingStatus
        get() = ReelTrackingEngine.resolveTrackingStatus(
            isInstagramInstalled = trackingState.isInstagramInstalled,
            isTrackingPaused = preferences.trackingPaused || trackingState.isTrackingPaused,
            usageAccessGranted = permissions.usageAccessGranted,
            accessibilityEnabled = permissions.accessibilityEnabled,
            usedFallbackAggregate = trackingState.usedFallbackAggregate
        )

    val todayAccuracyTier: TelemetryAccuracyTier
        get() = when {
            today != null -> today.resolvedAccuracyTier()
            permissions.accessibilityEnabled && permissions.usageAccessGranted -> TelemetryAccuracyTier.SIGNAL_ASSISTED
            permissions.usageAccessGranted -> TelemetryAccuracyTier.USAGE_ESTIMATE
            else -> TelemetryAccuracyTier.UNAVAILABLE
        }

    val quotaProgress: Float
        get() = (todayReels.toFloat() / preferences.dailyReelQuota.coerceAtLeast(1)).coerceIn(0f, 1.5f)

    val quotaPercentInt: Int
        get() = ((todayReels.toFloat() / preferences.dailyReelQuota.coerceAtLeast(1)) * 100f).toInt()

    val currentStatusEmoji: String
        get() = preferences.emojiThresholds.emojiFor(todayReels)

    val currentStatusLabel: String
        get() = preferences.emojiThresholds.labelFor(todayReels)

    val weeklyPulse: List<DailyTelemetryEntity>
        get() = sevenDaySummary?.dailySeries ?: emptyList()

    val weeklyDailyAvgForegroundMinutes: Int
        get() = sevenDaySummary?.dailyAvgForegroundMinutes ?: 0

    val weeklyPeakDay: DailyTelemetryEntity?
        get() = sevenDaySummary?.peakDay

    val weeklyPeakWindowLabel: String
        get() = sevenDaySummary?.peakWindowLabel ?: "--"

    val avgSessionMinutes: Float
        get() = sevenDaySummary?.avgSessionMinutes ?: 0f

    companion object {
        fun buildState(
            prefs: UserPreferences,
            permissions: PermissionSnapshot,
            trackingState: TrackingEngineState,
            today: DailyTelemetryEntity?,
            allDaily: List<DailyTelemetryEntity>,
            allHourly: List<HourlyUsageEntity>,
            sessions: List<ScrollSessionEntity>,
            lastSyncLabel: String,
            isSyncing: Boolean = false,
            bannerMessage: String? = null,
            nowMillis: Long = System.currentTimeMillis()
        ): DashboardUiState {
            val todayKey = AnalyticsCalculator.dateKeyFromMillis(nowMillis)
            val summary7d = AnalyticsCalculator.summarize(
                range = AnalyticsRange.SEVEN_DAYS,
                dailyRows = allDaily,
                hourlyRows = allHourly,
                sessionRows = sessions,
                trackingState = trackingState,
                nowMillis = nowMillis
            )
            val oppToday = OpportunityCostCalculator.calculate(
                horizon = OpportunityHorizon.TODAY,
                today = today,
                sevenDaySummary = summary7d,
                trackingState = trackingState
            )
            val series = summary7d.dailySeries
            val yesterdayRow = if (series.size >= 2) series[series.size - 2] else null
            val todayFg = today?.instagramForegroundSeconds ?: 0
            val yestFg = yesterdayRow?.instagramForegroundSeconds ?: 0
            val vsYest = if (yestFg > 0) {
                (((todayFg - yestFg).toFloat() / yestFg.toFloat()) * 100f).roundToInt()
            } else null

            val effectiveTracking = trackingState.copy(
                usageAccessGranted = permissions.usageAccessGranted,
                accessibilityEnabled = permissions.accessibilityEnabled,
                isTrackingPaused = prefs.trackingPaused || trackingState.isTrackingPaused
            )

            val opState = when {
                !effectiveTracking.isInstagramInstalled && !summary7d.hasData ->
                    DashboardOperationalState.INSTAGRAM_NOT_INSTALLED
                !effectiveTracking.usageAccessGranted && !summary7d.hasData ->
                    DashboardOperationalState.PERMISSION_REQUIRED
                effectiveTracking.isTrackingPaused ->
                    DashboardOperationalState.TRACKING_PAUSED
                !summary7d.hasData && today == null ->
                    DashboardOperationalState.EMPTY
                else -> DashboardOperationalState.READY
            }

            return DashboardUiState(
                operationalState = opState,
                preferences = prefs,
                permissions = permissions,
                trackingState = effectiveTracking,
                todayDateKey = todayKey,
                today = today,
                sevenDaySummary = summary7d,
                todayOpportunityCost = oppToday,
                todayVsYesterdayForegroundPercent = vsYest,
                isSyncing = isSyncing,
                lastSyncLabel = lastSyncLabel,
                bannerMessage = bannerMessage
            )
        }
    }
}

class DashboardViewModel(
    private val appContext: Context,
    private val repository: ReelMeterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val permissionsFlow = MutableStateFlow(PermissionStatusHelper.getSnapshot(appContext))

    init {
        observeTelemetry()
    }

    private fun observeTelemetry() {
        viewModelScope.launch {
            val dataBundle = combine(
                repository.preferences.preferencesFlow,
                repository.observeTodayTelemetry(),
                repository.allDailyTelemetry,
                repository.allHourlyUsage,
                repository.scrollSessions
            ) { prefs, today, allDaily, allHourly, sessions ->
                DashboardBundle(prefs, today, allDaily, allHourly, sessions)
            }

            combine(
                dataBundle,
                repository.trackingState,
                permissionsFlow,
                repository.lastSyncLabel
            ) { bundle, trackingState, permissions, syncLabel ->
                DashboardUiState.buildState(
                    prefs = bundle.prefs,
                    permissions = permissions,
                    trackingState = trackingState,
                    today = bundle.today,
                    allDaily = bundle.allDaily,
                    allHourly = bundle.allHourly,
                    sessions = bundle.sessions,
                    lastSyncLabel = syncLabel,
                    isSyncing = _uiState.value.isSyncing,
                    bannerMessage = _uiState.value.bannerMessage
                )
            }
                .catch { error ->
                    _uiState.update {
                        it.copy(
                            operationalState = DashboardOperationalState.ERROR,
                            errorMessage = error.localizedMessage ?: "Failed to load dashboard telemetry"
                        )
                    }
                }
                .collect { next ->
                    _uiState.value = next
                }
        }
    }

    private data class DashboardBundle(
        val prefs: UserPreferences,
        val today: DailyTelemetryEntity?,
        val allDaily: List<DailyTelemetryEntity>,
        val allHourly: List<HourlyUsageEntity>,
        val sessions: List<ScrollSessionEntity>
    )

    fun refreshPermissions(syncEngine: Boolean = true) {
        permissionsFlow.value = PermissionStatusHelper.getSnapshot(appContext)
        if (syncEngine) {
            viewModelScope.launch {
                repository.refreshTrackingStatus()
            }
        }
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

    fun toggleSoftFriction() {
        val next = !_uiState.value.preferences.softFrictionEnabled
        viewModelScope.launch {
            repository.preferences.setSoftFriction(next)
            _uiState.update {
                it.copy(
                    bannerMessage = if (next) {
                        "Soft Friction armed (${it.preferences.breathingDelaySeconds.toInt()}s mindful pause)"
                    } else {
                        "Soft Friction paused"
                    }
                )
            }
        }
    }

    fun logMindfulCheckInSession() {
        viewModelScope.launch {
            repository.logQuickSession(reels = 5, minutes = 4)
            _uiState.update {
                it.copy(bannerMessage = "Logged 5 Reels (4m) manual check-in to today's telemetry")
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
                    return DashboardViewModel(app, ReelMeterRepository.getInstance(app)) as T
                }
            }
        }
    }
}
