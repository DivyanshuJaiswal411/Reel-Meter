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
import com.example.domain.analytics.OpportunityCostAssumptions
import com.example.domain.analytics.OpportunityCostCalculator
import com.example.domain.analytics.OpportunityCostResult
import com.example.domain.analytics.TelemetryCoverageStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OpportunityCostOperationalState {
    LOADING,
    READY,
    ZERO_USAGE,
    PERMISSION_REQUIRED,
    TRACKING_PAUSED,
    INSTAGRAM_NOT_INSTALLED,
    ERROR
}

data class OpportunityCostUiState(
    val operationalState: OpportunityCostOperationalState = OpportunityCostOperationalState.LOADING,
    val selectedHorizon: OpportunityHorizon = OpportunityHorizon.TODAY,
    val variantIndex: Int = 0,
    val assumptions: OpportunityCostAssumptions = OpportunityCostAssumptions(),
    val preferences: UserPreferences = UserPreferences(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val trackingState: TrackingEngineState = TrackingEngineState(),
    val result: OpportunityCostResult? = null,
    val todayEstimatedReelMinutes: Int = 0,
    val todayForegroundMinutes: Int = 0,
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
            horizon: OpportunityHorizon,
            variantIndex: Int,
            assumptions: OpportunityCostAssumptions,
            prefs: UserPreferences,
            permissions: PermissionSnapshot,
            trackingState: TrackingEngineState,
            today: DailyTelemetryEntity?,
            allDaily: List<DailyTelemetryEntity>,
            allHourly: List<HourlyUsageEntity>,
            sessions: List<ScrollSessionEntity>,
            bannerMessage: String? = null,
            nowMillis: Long = System.currentTimeMillis()
        ): OpportunityCostUiState {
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

            val calcResult = OpportunityCostCalculator.calculate(
                horizon = horizon,
                today = today,
                sevenDaySummary = sevenDaySummary,
                trackingState = effectiveTracking,
                assumptions = assumptions,
                variantIndex = variantIndex
            )

            val opState = when {
                calcResult.coverageStatus == TelemetryCoverageStatus.INSTAGRAM_NOT_INSTALLED ->
                    OpportunityCostOperationalState.INSTAGRAM_NOT_INSTALLED
                calcResult.coverageStatus == TelemetryCoverageStatus.PERMISSION_REQUIRED ->
                    OpportunityCostOperationalState.PERMISSION_REQUIRED
                calcResult.coverageStatus == TelemetryCoverageStatus.TRACKING_PAUSED && calcResult.estimatedReelSeconds == 0 ->
                    OpportunityCostOperationalState.TRACKING_PAUSED
                calcResult.estimatedReelSeconds <= 0 ->
                    OpportunityCostOperationalState.ZERO_USAGE
                else -> OpportunityCostOperationalState.READY
            }

            return OpportunityCostUiState(
                operationalState = opState,
                selectedHorizon = horizon,
                variantIndex = variantIndex,
                assumptions = calcResult.normalizedAssumptions,
                preferences = prefs,
                permissions = permissions,
                trackingState = effectiveTracking,
                result = calcResult,
                todayEstimatedReelMinutes = (today?.estimatedReelSeconds ?: 0) / 60,
                todayForegroundMinutes = (today?.instagramForegroundSeconds ?: 0) / 60,
                bannerMessage = bannerMessage
            )
        }
    }
}

class OpportunityCostViewModel(
    private val appContext: Context,
    private val repository: ReelMeterRepository
) : ViewModel() {

    private val horizonFlow = MutableStateFlow(OpportunityHorizon.TODAY)
    private val variantIndexFlow = MutableStateFlow(0)
    private val assumptionsFlow = MutableStateFlow(OpportunityCostAssumptions())
    private val permissionsFlow = MutableStateFlow(PermissionStatusHelper.getSnapshot(appContext))

    private val _uiState = MutableStateFlow(OpportunityCostUiState())
    val uiState: StateFlow<OpportunityCostUiState> = _uiState.asStateFlow()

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
            ) { prefs, today, daily, hourly, sessions ->
                OpportunityBundle(prefs, today, daily, hourly, sessions)
            }

            val configBundle = combine(
                horizonFlow,
                variantIndexFlow,
                assumptionsFlow,
                permissionsFlow,
                repository.trackingState
            ) { horizon, variant, assumptions, perms, tracking ->
                ConfigBundle(horizon, variant, assumptions, perms, tracking)
            }

            combine(dataBundle, configBundle) { data, cfg ->
                OpportunityCostUiState.buildState(
                    horizon = cfg.horizon,
                    variantIndex = cfg.variantIndex,
                    assumptions = cfg.assumptions,
                    prefs = data.prefs,
                    permissions = cfg.permissions,
                    trackingState = cfg.trackingState,
                    today = data.today,
                    allDaily = data.daily,
                    allHourly = data.hourly,
                    sessions = data.sessions,
                    bannerMessage = _uiState.value.bannerMessage
                )
            }
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            operationalState = OpportunityCostOperationalState.ERROR,
                            errorMessage = err.localizedMessage ?: "Failed to compute opportunity cost"
                        )
                    }
                }
                .collect { next ->
                    _uiState.value = next
                }
        }
    }

    private data class OpportunityBundle(
        val prefs: UserPreferences,
        val today: DailyTelemetryEntity?,
        val daily: List<DailyTelemetryEntity>,
        val hourly: List<HourlyUsageEntity>,
        val sessions: List<ScrollSessionEntity>
    )

    private data class ConfigBundle(
        val horizon: OpportunityHorizon,
        val variantIndex: Int,
        val assumptions: OpportunityCostAssumptions,
        val permissions: PermissionSnapshot,
        val trackingState: TrackingEngineState
    )

    fun refreshPermissions(syncEngine: Boolean = true) {
        permissionsFlow.value = PermissionStatusHelper.getSnapshot(appContext)
        if (syncEngine) {
            viewModelScope.launch { repository.refreshTrackingStatus() }
        }
    }

    fun selectHorizon(horizon: OpportunityHorizon) {
        horizonFlow.value = horizon
    }

    fun reshuffleEquivalents() {
        variantIndexFlow.value = (variantIndexFlow.value + 1) % 3
    }

    fun updateAssumptions(updated: OpportunityCostAssumptions) {
        assumptionsFlow.value = updated.normalized()
    }

    fun setBreathingDelay(seconds: Float) {
        viewModelScope.launch {
            repository.preferences.setBreathingDelay(seconds)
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
                        "Gentle Pause armed (${prefs.breathingDelaySeconds.toInt()}s delay)"
                    } else {
                        "Gentle Pause disabled"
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
                    return OpportunityCostViewModel(app, ReelMeterRepository.getInstance(app)) as T
                }
            }
        }
    }
}
