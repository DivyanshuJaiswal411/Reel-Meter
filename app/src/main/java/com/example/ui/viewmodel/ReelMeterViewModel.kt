package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.TelemetryDateUtils
import com.example.data.notifications.NotificationScheduler
import com.example.data.notifications.ReelMeterNotificationChannels
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.data.repository.ReelMeterRepository
import com.example.data.repository.TelemetryAggregation
import com.example.data.sync.ManualSyncCoordinator
import com.example.data.sync.TelemetrySyncScheduler
import com.example.data.telemetry.PermissionStatusHelper
import com.example.service.ReelIslandOverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ReelMeterViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ReelMeterRepository.getInstance(application)
    private val manualSyncCoordinator = ManualSyncCoordinator()
    private val _uiState = MutableStateFlow(ReelMeterUiState())
    val uiState: StateFlow<ReelMeterUiState> = _uiState.asStateFlow()

    init {
        refreshPermissions()
        observeData()
    }

    private fun observeData() {
        viewModelScope.launch {
            val coreFlow = combine(
                repository.preferences.preferencesFlow,
                repository.observeTodayTelemetry(),
                repository.recentFourteenDaysWindow,
                repository.allDailyTelemetry
            ) { prefs, today, fourteenDays, allDaily ->
                CoreDataTuple(prefs, today, fourteenDays, allDaily)
            }

            combine(
                coreFlow,
                repository.allHourlyUsage,
                repository.scrollSessions,
                repository.trackingState
            ) { core, allHourly, sessions, trackingState ->
                val prevWeek = if (core.fourteenDays.size >= 14) core.fourteenDays.take(7) else emptyList()
                val currentWeek = if (core.fourteenDays.size >= 7) core.fourteenDays.takeLast(7) else core.fourteenDays
                val aggregatedHourly = TelemetryAggregation.aggregateHourlyAcrossDays(allHourly)

                _uiState.value.copy(
                    hasLoadedPrefs = true,
                    preferences = core.prefs,
                    trackingState = trackingState,
                    todayDateKey = TelemetryDateUtils.todayDateKey(),
                    today = core.today,
                    weekly = currentWeek,
                    previousWeek = prevWeek,
                    allDaily = core.allDaily,
                    hourly = aggregatedHourly,
                    sessions = sessions,
                    selectedChartDayIndex = _uiState.value.selectedChartDayIndex.coerceIn(
                        0,
                        (currentWeek.size - 1).coerceAtLeast(0)
                    )
                )
            }.collect { nextState ->
                _uiState.value = nextState
            }
        }
    }

    private data class CoreDataTuple(
        val prefs: com.example.data.preferences.UserPreferences,
        val today: com.example.data.local.DailyTelemetryEntity?,
        val fourteenDays: List<com.example.data.local.DailyTelemetryEntity>,
        val allDaily: List<com.example.data.local.DailyTelemetryEntity>
    )

    fun refreshPermissions() {
        val snapshot = PermissionStatusHelper.getSnapshot(getApplication())
        _uiState.update { it.copy(permissions = snapshot) }
        viewModelScope.launch {
            if (snapshot.notificationPermissionGranted && _uiState.value.preferences.notificationPermissionDenied) {
                repository.preferences.recordNotificationPermissionResult(granted = true, denied = false)
            }
            val engineState = repository.refreshTrackingStatus()
            if (engineState.usageAccessGranted && engineState.isInstagramInstalled && !engineState.isTrackingPaused) {
                val outcome = repository.syncLiveTelemetry()
                _uiState.update {
                    it.copy(
                        lastSyncLabel = if (outcome.syncedFromSystem) "Just now" else outcome.trackingStatus.label
                    )
                }
            }
        }
    }

    fun openUsageAccessSettings() {
        PermissionStatusHelper.openUsageAccessSettings(getApplication())
    }

    fun openOverlaySettings() {
        PermissionStatusHelper.openOverlaySettings(getApplication())
    }

    fun openAccessibilitySettings() {
        PermissionStatusHelper.openAccessibilitySettings(getApplication())
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.preferences.setOnboardingCompleted(true)
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch {
            repository.preferences.setOnboardingCompleted(false)
        }
    }

    fun syncTelemetry() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            val outcome = repository.syncLiveTelemetry()
            val syncLabel = when {
                outcome.syncedFromSystem -> "Just now"
                else -> outcome.trackingStatus.label
            }
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    lastSyncLabel = syncLabel,
                    statusBannerMessage = outcome.message
                )
            }
        }
    }

    fun syncTelemetryToCloud() {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            try {
                val result = manualSyncCoordinator.syncTelemetryThenEnqueueCloud(
                    refreshTelemetry = { repository.syncLiveTelemetry() },
                    hasPendingUploads = { repository.hasPendingCloudUploads() },
                    enqueueCloudSync = { TelemetrySyncScheduler.enqueueManualSync(getApplication()) }
                )
                if (!result.executed) return@launch
                val syncLabel = when {
                    result.telemetryRefreshed -> "Just now"
                    result.syncOutcome != null -> result.syncOutcome.trackingStatus.label
                    else -> "Sync failed"
                }
                _uiState.update {
                    it.copy(
                        lastSyncLabel = syncLabel,
                        statusBannerMessage = result.message
                    )
                }
            } finally {
                _uiState.update { it.copy(isSyncing = false) }
            }
        }
    }

    fun setTrackingPaused(paused: Boolean) {
        viewModelScope.launch {
            repository.setTrackingPaused(paused)
            val app = getApplication<Application>()
            val prefs = _uiState.value.preferences
            val perms = PermissionStatusHelper.getSnapshot(app)
            ReelIslandOverlayService.syncServiceState(
                context = app,
                reelIslandEnabled = prefs.reelIslandEnabled,
                overlayGranted = perms.overlayGranted,
                usageAccessGranted = perms.usageAccessGranted,
                isInstagramInstalled = _uiState.value.trackingState.isInstagramInstalled,
                isTrackingPaused = paused
            )
            NotificationScheduler.syncMonitoringSchedule(
                context = app,
                prefs = prefs.copy(trackingPaused = paused),
                hasNotificationPermission = perms.notificationPermissionGranted
            )
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (paused) {
                        "Instagram telemetry tracking paused"
                    } else {
                        "Instagram telemetry tracking resumed"
                    }
                )
            }
        }
    }

    fun logMindfulCheckInSession() {
        viewModelScope.launch {
            repository.logQuickSession(reels = 5, minutes = 4)
            _uiState.update {
                it.copy(statusBannerMessage = "Logged 5 Reels (4m) manual check-in to today's telemetry")
            }
        }
    }

    fun toggleSoftFriction(enabled: Boolean? = null) {
        val next = enabled ?: !_uiState.value.preferences.softFrictionEnabled
        viewModelScope.launch {
            repository.preferences.setSoftFriction(next)
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (next) {
                        "Soft Friction armed (${it.preferences.breathingDelaySeconds.toInt()}s mindful pause)"
                    } else {
                        "Soft Friction paused"
                    }
                )
            }
        }
    }

    fun setBreathingDelay(seconds: Float) {
        viewModelScope.launch {
            repository.preferences.setBreathingDelay(seconds)
        }
    }

    fun toggleSleepGuard(enabled: Boolean? = null, startHour: Int = 21, endHour: Int = 7) {
        val next = enabled ?: !_uiState.value.preferences.sleepGuardEnabled
        viewModelScope.launch {
            repository.preferences.setSleepGuard(next, startHour, endHour)
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (next) {
                        "Sleep-Guard Friction active from ${formatHour24(startHour)}"
                    } else {
                        "Sleep-Guard Friction disabled"
                    }
                )
            }
        }
    }

    fun selectAnalyticsRange(range: AnalyticsRange) {
        _uiState.update { it.copy(selectedAnalyticsRange = range) }
    }

    fun selectChartDay(index: Int) {
        _uiState.update { it.copy(selectedChartDayIndex = index) }
    }

    fun selectInsightFilter(filter: InsightFilter) {
        _uiState.update { it.copy(selectedInsightFilter = filter) }
    }

    fun selectOpportunityHorizon(horizon: OpportunityHorizon) {
        _uiState.update { it.copy(selectedHorizon = horizon) }
    }

    fun reshuffleEquivalents() {
        _uiState.update { it.copy(equivalentVariantIndex = (it.equivalentVariantIndex + 1) % 3) }
    }

    fun selectPreviewTier(tier: ThresholdPreviewTier) {
        _uiState.update { it.copy(selectedPreviewTier = tier) }
    }

    fun updateEmojiThresholds(lowMax: Int, moderateMax: Int, highMax: Int) {
        viewModelScope.launch {
            val clean = EmojiThresholds(lowMax, moderateMax, highMax).normalized()
            repository.preferences.updateEmojiThresholds(clean)
            _uiState.update {
                it.copy(
                    statusBannerMessage = "Thresholds updated: 0-${clean.lowMax}, ${clean.lowMax + 1}-${clean.moderateMax}, ${clean.moderateMax + 1}-${clean.highMax}, ${clean.highMax + 1}+"
                )
            }
        }
    }

    fun toggleReelIslandOverlay(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setReelIslandEnabled(enabled)
            val app = getApplication<Application>()
            val perms = PermissionStatusHelper.getSnapshot(app)
            val tracking = _uiState.value.trackingState
            ReelIslandOverlayService.syncServiceState(
                context = app,
                reelIslandEnabled = enabled,
                overlayGranted = perms.overlayGranted,
                usageAccessGranted = perms.usageAccessGranted,
                isInstagramInstalled = tracking.isInstagramInstalled,
                isTrackingPaused = _uiState.value.preferences.trackingPaused
            )
            if (enabled) {
                val missing = buildList {
                    if (!perms.overlayGranted) add("Display Over Apps")
                    if (!perms.usageAccessGranted) add("Usage Access")
                }
                if (missing.isNotEmpty()) {
                    _uiState.update {
                        it.copy(statusBannerMessage = "Reel Island enabled — grant ${missing.joinToString(" & ")} to activate overlay")
                    }
                }
            }
        }
    }

    fun setIslandAlignment(alignment: IslandAlignment) {
        viewModelScope.launch {
            repository.preferences.setIslandAlignment(alignment)
        }
    }

    fun setIslandOpacity(opacity: Float) {
        viewModelScope.launch {
            repository.preferences.setIslandOpacity(opacity)
        }
    }

    fun setIslandScale(scale: IslandScale) {
        viewModelScope.launch {
            repository.preferences.setIslandScale(scale)
        }
    }

    fun updateUserProfile(name: String, handle: String, email: String) {
        viewModelScope.launch {
            repository.preferences.updateProfile(name, handle, email)
            _uiState.update { it.copy(statusBannerMessage = "Profile updated") }
        }
    }

    fun updateDailyQuota(reelQuota: Int, minuteQuota: Int) {
        viewModelScope.launch {
            repository.preferences.updateQuota(reelQuota, minuteQuota)
            _uiState.update { it.copy(statusBannerMessage = "Daily target updated to $reelQuota reels") }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setNotificationsEnabled(enabled)
            val app = getApplication<Application>()
            val prefs = _uiState.value.preferences.copy(notificationsEnabled = enabled)
            NotificationScheduler.syncMonitoringSchedule(
                context = app,
                prefs = prefs,
                hasNotificationPermission = PermissionStatusHelper.hasNotificationPermission(app)
            )
        }
    }

    fun setQuotaAlerts(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setQuotaAlertsEnabled(enabled)
            val app = getApplication<Application>()
            NotificationScheduler.syncMonitoringSchedule(
                context = app,
                prefs = _uiState.value.preferences.copy(quotaAlertsEnabled = enabled),
                hasNotificationPermission = PermissionStatusHelper.hasNotificationPermission(app)
            )
        }
    }

    fun setMindfulRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setMindfulRemindersEnabled(enabled)
            val app = getApplication<Application>()
            NotificationScheduler.syncMonitoringSchedule(
                context = app,
                prefs = _uiState.value.preferences.copy(mindfulRemindersEnabled = enabled),
                hasNotificationPermission = PermissionStatusHelper.hasNotificationPermission(app)
            )
        }
    }

    fun setQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        viewModelScope.launch {
            repository.preferences.setQuietHours(enabled, startHour, endHour)
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (enabled) {
                        "Notification quiet hours set (${formatHour24(startHour)} – ${formatHour24(endHour)})"
                    } else {
                        "Notification quiet hours disabled"
                    }
                )
            }
        }
    }

    fun setReminderCooldownMinutes(minutes: Int) {
        viewModelScope.launch {
            repository.preferences.setReminderCooldownMinutes(minutes)
        }
    }

    fun onNotificationPermissionResult(granted: Boolean, denied: Boolean) {
        viewModelScope.launch {
            repository.preferences.recordNotificationPermissionResult(granted = granted, denied = denied)
            val app = getApplication<Application>()
            NotificationScheduler.syncMonitoringSchedule(
                context = app,
                prefs = _uiState.value.preferences,
                hasNotificationPermission = PermissionStatusHelper.hasNotificationPermission(app)
            )
            refreshPermissions()
            _uiState.update {
                it.copy(
                    statusBannerMessage = if (granted) {
                        "Notifications enabled"
                    } else {
                        "Notifications permission declined — local tracking continues"
                    }
                )
            }
        }
    }

    fun openNotificationSettings() {
        PermissionStatusHelper.openNotificationSettings(getApplication())
    }

    fun openNotificationChannelSettings() {
        PermissionStatusHelper.openNotificationChannelSettings(
            context = getApplication(),
            channelId = ReelMeterNotificationChannels.CHANNEL_DAILY_ALERTS
        )
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            repository.preferences.setThemeMode(mode)
        }
    }

    fun shareExportedData(format: String) {
        viewModelScope.launch {
            val content = if (format == "JSON") {
                repository.buildJsonExport()
            } else {
                repository.buildCsvExport()
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "ReelMeter Telemetry Export ($format)")
                putExtra(Intent.EXTRA_TEXT, content)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, "Export ReelMeter Telemetry ($format)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { getApplication<Application>().startActivity(chooser) }
        }
    }

    fun clearAllLocalData() {
        viewModelScope.launch {
            ReelIslandOverlayService.stop(getApplication())
            repository.clearAllLocalTelemetry()
            repository.preferences.resetAll()
            repository.preferences.setOnboardingCompleted(true)
            _uiState.update { it.copy(statusBannerMessage = "All local telemetry and settings cleared to zero") }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }
}

fun formatMinutesToHoursMins(totalMinutes: Int): String {
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m" else "${m}m"
}

fun formatHour24(hour: Int): String {
    return when {
        hour == 0 -> "12:00 AM"
        hour < 12 -> "$hour:00 AM"
        hour == 12 -> "12:00 PM"
        else -> "${hour - 12}:00 PM"
    }
}
