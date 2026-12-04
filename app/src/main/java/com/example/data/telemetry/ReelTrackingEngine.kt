package com.example.data.telemetry

import android.content.Context
import androidx.room.withTransaction
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryCheckpointEntity
import com.example.data.local.TelemetryDateUtils
import com.example.data.notifications.ReelMeterNotificationManager
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar

/**
 * Central tracking owner for ReelMeter (Stage 3, refined in Stage 7).
 *
 * Responsibilities:
 * - Reconstructs Instagram (com.instagram.android) foreground sessions from UsageEvents
 * - Reconciles UsageEvents sessions, INTERVAL_DAILY fallback snapshots, and optional
 *   confidence-scored Accessibility-assisted signals idempotently without daily/hourly double-counting
 * - Keeps reelsDetected reserved strictly for verified detections / manual check-ins
 * - Persists monotonic checkpoints, open-session state, and AccessibilityCoordinatorSnapshot across restarts
 * - Exposes observable TrackingEngineState for ViewModels and ReelIslandOverlayService
 */
class ReelTrackingEngine private constructor(
    private val appContext: Context
) {
    private val database = ReelMeterDatabase.getInstance(appContext)
    private val dao = database.telemetryDao()
    private val preferences = UserPreferencesRepository(appContext)
    private val usageTelemetryManager = UsageTelemetryManager(appContext)
    private val signalCoordinator = AccessibilitySignalCoordinator()
    private val syncMutex = Mutex()

    private val _state = MutableStateFlow(TrackingEngineState())
    val state: StateFlow<TrackingEngineState> = _state.asStateFlow()

    @Volatile
    private var lastAccessibilityWindowMillis: Long = 0L

    @Volatile
    private var hasHydratedCoordinator: Boolean = false

    private suspend fun ensureCoordinatorHydratedLocked(
        todayKey: String,
        isSessionOpen: Boolean,
        nowMillis: Long
    ) {
        if (hasHydratedCoordinator) return
        val persisted = preferences.getAccessibilityCoordinatorSnapshot()
        if (persisted != null) {
            signalCoordinator.restoreSnapshot(
                snapshot = persisted,
                todayDateKey = todayKey,
                isSessionOpen = isSessionOpen,
                nowMillis = nowMillis
            )
        }
        hasHydratedCoordinator = true
    }

    suspend fun refreshStatus(): TrackingEngineState {
        val nowMillis = System.currentTimeMillis()
        val prefs = preferences.preferencesFlow.first()
        val perms = PermissionStatusHelper.getSnapshot(appContext)
        val installed = usageTelemetryManager.isInstagramInstalled()
        val checkpoint = dao.getCheckpointOnce()
        val openStart = preferences.getOpenInstagramSessionStartMillis()
        val todayKey = TelemetryDateUtils.todayDateKey(nowMillis)
        val todaySnapshot = preferences.getDailySourceSnapshots()[todayKey]

        syncMutex.withLock {
            ensureCoordinatorHydratedLocked(
                todayKey = todayKey,
                isSessionOpen = openStart > 0L,
                nowMillis = nowMillis
            )
        }

        val accStats = signalCoordinator.currentStats()
        val status = resolveTrackingStatus(
            isInstagramInstalled = installed,
            isTrackingPaused = prefs.trackingPaused,
            usageAccessGranted = perms.usageAccessGranted,
            accessibilityEnabled = perms.accessibilityEnabled,
            usedFallbackAggregate = _state.value.usedFallbackAggregate
        )

        val screenInteractiveAndUnlocked = usageTelemetryManager.isScreenInteractive() &&
            !PermissionStatusHelper.isKeyguardLocked(appContext)
        val nextState = _state.value.copy(
            trackingStatus = status,
            isInstagramInstalled = installed,
            usageAccessGranted = perms.usageAccessGranted,
            overlayGranted = perms.overlayGranted,
            accessibilityEnabled = perms.accessibilityEnabled,
            isTrackingPaused = prefs.trackingPaused,
            isInstagramInForeground = installed &&
                perms.usageAccessGranted &&
                !prefs.trackingPaused &&
                openStart > 0L &&
                screenInteractiveAndUnlocked,
            activeSessionStartMillis = openStart,
            lastProcessedEventMillis = checkpoint?.lastProcessedUsageEventMillis ?: 0L,
            rawScrollSignalsObserved = accStats.rawSignalsObserved,
            suppressedScrollSignalsObserved = accStats.suppressedSignalsCount,
            accessibilityEstimatedReelsToday = todaySnapshot?.accessibilityEstimatedReels ?: 0,
            dailyConfidencePercent = todaySnapshot?.detectionConfidencePercent ?: 0,
            dailyEstimateSource = todaySnapshot?.lastEstimateSource ?: EstimateSource.NONE,
            activeWindowContext = accStats.windowContext
        )
        _state.value = nextState
        return nextState
    }

    suspend fun syncUsageEvents(nowMillis: Long = System.currentTimeMillis()): TelemetrySyncOutcome {
        val outcome = syncMutex.withLock {
            syncUsageEventsLocked(nowMillis)
        }
        if (outcome.syncedFromSystem) {
            runCatching {
                ReelMeterNotificationManager.evaluateAndNotify(appContext, nowMillis)
            }
        }
        return outcome
    }

    private suspend fun syncUsageEventsLocked(nowMillis: Long): TelemetrySyncOutcome {
        val prefs = preferences.preferencesFlow.first()
        val perms = PermissionStatusHelper.getSnapshot(appContext)
        val installed = usageTelemetryManager.isInstagramInstalled()
        val todayKey = TelemetryDateUtils.todayDateKey(nowMillis)
        val openStartBefore = preferences.getOpenInstagramSessionStartMillis()

        ensureCoordinatorHydratedLocked(
            todayKey = todayKey,
            isSessionOpen = openStartBefore > 0L,
            nowMillis = nowMillis
        )

        if (!installed) {
            signalCoordinator.onForegroundSessionEnded()
            preferences.saveAccessibilityCoordinatorSnapshot(signalCoordinator.exportSnapshot(todayKey))
            _state.update {
                it.copy(
                    trackingStatus = TrackingStatus.INSTAGRAM_NOT_INSTALLED,
                    isInstagramInstalled = false,
                    usageAccessGranted = perms.usageAccessGranted,
                    overlayGranted = perms.overlayGranted,
                    accessibilityEnabled = perms.accessibilityEnabled,
                    isTrackingPaused = prefs.trackingPaused,
                    isInstagramInForeground = false,
                    activeWindowContext = WindowScrollContext.UNKNOWN,
                    lastError = null
                )
            }
            return TelemetrySyncOutcome(
                trackingStatus = TrackingStatus.INSTAGRAM_NOT_INSTALLED,
                syncedFromSystem = false,
                reconstructedSessionsCount = 0,
                instagramForegroundMinutesToday = 0,
                estimatedReelsToday = 0,
                message = "Instagram (com.instagram.android) is not installed on this device"
            )
        }

        if (prefs.trackingPaused) {
            signalCoordinator.onForegroundSessionEnded()
            preferences.saveAccessibilityCoordinatorSnapshot(signalCoordinator.exportSnapshot(todayKey))
            _state.update {
                it.copy(
                    trackingStatus = TrackingStatus.TRACKING_PAUSED,
                    isInstagramInstalled = true,
                    usageAccessGranted = perms.usageAccessGranted,
                    overlayGranted = perms.overlayGranted,
                    accessibilityEnabled = perms.accessibilityEnabled,
                    isTrackingPaused = true,
                    isInstagramInForeground = false,
                    activeWindowContext = WindowScrollContext.UNKNOWN,
                    lastError = null
                )
            }
            return TelemetrySyncOutcome(
                trackingStatus = TrackingStatus.TRACKING_PAUSED,
                syncedFromSystem = false,
                reconstructedSessionsCount = 0,
                instagramForegroundMinutesToday = 0,
                estimatedReelsToday = 0,
                message = "Telemetry tracking is paused"
            )
        }

        if (!perms.usageAccessGranted) {
            signalCoordinator.onForegroundSessionEnded()
            preferences.saveAccessibilityCoordinatorSnapshot(signalCoordinator.exportSnapshot(todayKey))
            _state.update {
                it.copy(
                    trackingStatus = TrackingStatus.PERMISSION_UNAVAILABLE,
                    isInstagramInstalled = true,
                    usageAccessGranted = false,
                    overlayGranted = perms.overlayGranted,
                    accessibilityEnabled = perms.accessibilityEnabled,
                    isTrackingPaused = false,
                    isInstagramInForeground = false,
                    activeWindowContext = WindowScrollContext.UNKNOWN,
                    lastError = "Usage Access permission missing"
                )
            }
            return TelemetrySyncOutcome(
                trackingStatus = TrackingStatus.PERMISSION_UNAVAILABLE,
                syncedFromSystem = false,
                reconstructedSessionsCount = 0,
                instagramForegroundMinutesToday = 0,
                estimatedReelsToday = 0,
                message = "Usage Access permission required for live Android telemetry"
            )
        }

        val checkpoint = dao.getCheckpointOnce()
        val checkpointMillis = checkpoint?.lastProcessedUsageEventMillis ?: 0L
        val openSessionStartMillis = openStartBefore
        val snapshots = preferences.getDailySourceSnapshots().toMutableMap()

        val queryStartMillis = if (checkpointMillis <= 0L) {
            TelemetryDateUtils.dayStartMillis(
                TelemetryDateUtils.dateKeyDaysAgo(INITIAL_LOOKBACK_DAYS - 1, nowMillis)
            )
        } else {
            (checkpointMillis - OVERLAP_LOOKBACK_MS).coerceAtLeast(0L)
        }

        val rawSignals = usageTelemetryManager.queryUsageEvents(queryStartMillis, nowMillis)
        val reconstruction = UsageSessionReconstructor.reconstruct(
            rawSignals = rawSignals,
            checkpointMillis = checkpointMillis,
            initialOpenSessionStartMillis = openSessionStartMillis,
            queryEndMillis = nowMillis
        )

        val todayStartMillis = TelemetryDateUtils.dayStartMillis(todayKey)
        val deltaByDate = reconstruction.dailyDeltas.associateBy { it.dateKey }
        val touchedDateKeys = (deltaByDate.keys + todayKey).toSortedSet()

        val todayAggregateSeconds = if (!reconstruction.isInstagramCurrentlyForeground) {
            usageTelemetryManager.queryDailyAggregateInstagramSeconds(
                dayStartMillis = todayStartMillis,
                endTimeMillis = nowMillis
            )
        } else {
            null
        }

        var usedFallbackAggregate = false
        val accStats = signalCoordinator.currentStats()

        database.withTransaction {
            // 1. Apply hourly deltas from newly processed UsageEvents (reconciled against pending hourly
            //    Accessibility increments so UsageEvents + Accessibility never double-count in hourly_usage)
            for (hDelta in reconstruction.hourlyDeltas) {
                val existingHour = dao.getHourlyRowOnce(hDelta.dateKey, hDelta.hour)
                val daySnapshot = snapshots[hDelta.dateKey]
                val pendingAccForHour = daySnapshot?.pendingHourlyAccessibilityReels?.get(hDelta.hour) ?: 0
                val priorNonPendingReels = ((existingHour?.reelsEstimated ?: 0) - pendingAccForHour).coerceAtLeast(0)
                val mergedHourReels = priorNonPendingReels + maxOf(hDelta.reelsEstimated, pendingAccForHour)

                dao.upsertHourly(
                    HourlyUsageEntity(
                        dateKey = hDelta.dateKey,
                        hour = hDelta.hour,
                        instagramForegroundSeconds = (existingHour?.instagramForegroundSeconds ?: 0) + hDelta.instagramForegroundSeconds,
                        estimatedReelSeconds = (existingHour?.estimatedReelSeconds ?: 0) + hDelta.estimatedReelSeconds,
                        reelsDetected = existingHour?.reelsDetected ?: 0,
                        reelsEstimated = mergedHourReels,
                        updatedAtMillis = nowMillis,
                        syncState = SyncStatus.PENDING_UPLOAD.name
                    )
                )
            }

            // 2. Reconcile daily totals idempotently against UsageEvents + INTERVAL_DAILY snapshot ceiling
            for (dateKey in touchedDateKeys) {
                val existing = dao.getDailyByKeyOnce(dateKey)
                val currentSnapshot = snapshots[dateKey] ?: DailySourceSnapshot(dateKey = dateKey)
                val hours = dao.getHourlyForDateOnce(dateKey)
                val bestHour = hours.maxByOrNull { it.instagramForegroundSeconds }
                val peakHour = if (bestHour != null && bestHour.instagramForegroundSeconds > 0) {
                    bestHour.hour
                } else {
                    existing?.peakHour ?: -1
                }

                val aggregateForDay = if (dateKey == todayKey) todayAggregateSeconds else null
                val suppressedForDay = if (dateKey == todayKey) {
                    maxOf(currentSnapshot.suppressedScrollEvents, accStats.suppressedSignalsCount)
                } else {
                    currentSnapshot.suppressedScrollEvents
                }
                val confidenceForDay = if (dateKey == todayKey && accStats.acceptedConfidenceCount > 0) {
                    accStats.meanAcceptedConfidence
                } else {
                    currentSnapshot.meanSignalConfidence
                }

                val reconciled = DailyTelemetryReconciler.reconcileUsageAndFallback(
                    currentSnapshot = currentSnapshot,
                    existingEntity = existing,
                    eventDelta = deltaByDate[dateKey],
                    observedDailyAggregateSeconds = aggregateForDay,
                    peakHour = peakHour,
                    newCheckpointMillis = reconstruction.newCheckpointMillis,
                    nowMillis = nowMillis,
                    suppressedScrollEvents = suppressedForDay,
                    meanSignalConfidence = confidenceForDay
                )

                snapshots[dateKey] = reconciled.updatedSnapshot
                if (dateKey == todayKey) {
                    usedFallbackAggregate = reconciled.usedFallbackAggregate
                }

                val hasMeaningfulData = existing != null ||
                    reconciled.dailyEntity.instagramForegroundSeconds > 0 ||
                    reconciled.dailyEntity.reelsEstimated > 0 ||
                    reconciled.dailyEntity.reelsDetected > 0

                if (hasMeaningfulData) {
                    dao.upsertDaily(reconciled.dailyEntity)
                }
            }

            // 3. Upsert reconstructed sessions (deterministic IDs prevent duplicates)
            if (reconstruction.sessions.isNotEmpty()) {
                dao.upsertSessions(reconstruction.sessions)
            }

            // 4. Persist monotonic checkpoint
            val baseCheckpoint = checkpoint ?: TelemetryCheckpointEntity()
            dao.upsertCheckpoint(
                baseCheckpoint.copy(
                    lastProcessedUsageEventMillis = reconstruction.newCheckpointMillis,
                    lastSyncStatus = "LOCAL_EVENTS_SYNCED",
                    lastSyncError = null
                )
            )
        }

        preferences.saveDailySourceSnapshots(snapshots)
        preferences.setOpenInstagramSessionStartMillis(reconstruction.openSessionStartMillis)

        if (!reconstruction.isInstagramCurrentlyForeground) {
            signalCoordinator.onForegroundSessionEnded()
        }
        preferences.saveAccessibilityCoordinatorSnapshot(signalCoordinator.exportSnapshot(todayKey))

        val todaySummary = dao.getDailyByKeyOnce(todayKey)
        val todaySnapshot = snapshots[todayKey]
        val todayMinutes = (todaySummary?.instagramForegroundSeconds ?: 0) / 60
        val todayEstReels = todaySummary?.reelsEstimated ?: 0

        val resolvedStatus = resolveTrackingStatus(
            isInstagramInstalled = true,
            isTrackingPaused = false,
            usageAccessGranted = true,
            accessibilityEnabled = perms.accessibilityEnabled,
            usedFallbackAggregate = usedFallbackAggregate
        )

        val screenInteractiveAndUnlocked = usageTelemetryManager.isScreenInteractive() &&
            !PermissionStatusHelper.isKeyguardLocked(appContext)
        val isFgNow = reconstruction.isInstagramCurrentlyForeground && screenInteractiveAndUnlocked
        val refreshedAccStats = signalCoordinator.currentStats()

        _state.update {
            it.copy(
                trackingStatus = resolvedStatus,
                isInstagramInstalled = true,
                usageAccessGranted = true,
                overlayGranted = perms.overlayGranted,
                accessibilityEnabled = perms.accessibilityEnabled,
                isTrackingPaused = false,
                isInstagramInForeground = isFgNow,
                activeSessionStartMillis = reconstruction.openSessionStartMillis,
                lastProcessedEventMillis = reconstruction.newCheckpointMillis,
                lastSyncTimestampMillis = nowMillis,
                rawScrollSignalsObserved = refreshedAccStats.rawSignalsObserved,
                suppressedScrollSignalsObserved = refreshedAccStats.suppressedSignalsCount,
                accessibilityEstimatedReelsToday = todaySnapshot?.accessibilityEstimatedReels ?: 0,
                dailyConfidencePercent = todaySummary?.detectionConfidencePercent ?: todaySnapshot?.detectionConfidencePercent ?: 0,
                dailyEstimateSource = todaySnapshot?.lastEstimateSource ?: EstimateSource.NONE,
                activeWindowContext = refreshedAccStats.windowContext,
                usedFallbackAggregate = usedFallbackAggregate,
                lastError = null
            )
        }

        val outcomeMessage = when {
            usedFallbackAggregate -> "Synced estimated daily usage (${todayMinutes}m Instagram; partial/empty UsageEvents)"
            reconstruction.sessions.isNotEmpty() ->
                "Synced ${reconstruction.sessions.size} session(s) • ${todayMinutes}m Instagram today"
            reconstruction.isInstagramCurrentlyForeground ->
                "Instagram session currently active • ${todayMinutes}m logged today"
            else -> "UsageEvents up to date (${todayMinutes}m Instagram today)"
        }

        return TelemetrySyncOutcome(
            trackingStatus = resolvedStatus,
            syncedFromSystem = true,
            reconstructedSessionsCount = reconstruction.sessions.size,
            instagramForegroundMinutesToday = todayMinutes,
            estimatedReelsToday = todayEstReels,
            usedFallbackAggregate = usedFallbackAggregate,
            message = outcomeMessage
        )
    }

    fun onAccessibilityWindowChanged(timestampMillis: Long = System.currentTimeMillis()) {
        onAccessibilityWindowChanged(WindowStateSignal(timestampMillis = timestampMillis))
    }

    fun onAccessibilityWindowChanged(signal: WindowStateSignal) {
        if (!_state.value.isTrackingPaused && usageTelemetryManager.isScreenInteractive()) {
            lastAccessibilityWindowMillis = signal.timestampMillis
            val nextContext = signalCoordinator.onWindowStateChanged(signal)
            _state.update { it.copy(activeWindowContext = nextContext) }
        }
    }

    suspend fun onAccessibilityScrollSignal(timestampMillis: Long = System.currentTimeMillis()): ScrollSignalDecision {
        return onAccessibilityScrollSignal(ScrollSignalSample(timestampMillis = timestampMillis))
    }

    suspend fun onAccessibilityScrollSignal(sample: ScrollSignalSample): ScrollSignalDecision {
        val timestampMillis = sample.timestampMillis
        return syncMutex.withLock {
            val prefs = preferences.preferencesFlow.first()
            val perms = PermissionStatusHelper.getSnapshot(appContext)
            val installed = usageTelemetryManager.isInstagramInstalled()
            val screenInteractive = usageTelemetryManager.isScreenInteractive()
            val todayKey = TelemetryDateUtils.dateKeyFromMillis(timestampMillis)

            ensureCoordinatorHydratedLocked(
                todayKey = todayKey,
                isSessionOpen = _state.value.isInstagramInForeground || preferences.getOpenInstagramSessionStartMillis() > 0L,
                nowMillis = timestampMillis
            )

            if (installed && perms.usageAccessGranted && !prefs.trackingPaused) {
                val timeSinceLastSync = timestampMillis - _state.value.lastSyncTimestampMillis
                if (!_state.value.isInstagramInForeground || timeSinceLastSync > 10_000L) {
                    syncUsageEventsLocked(timestampMillis)
                }
            }

            val engineState = _state.value
            val hasRecentAccessibilityWindow = lastAccessibilityWindowMillis > 0L &&
                (timestampMillis - lastAccessibilityWindowMillis) <= ACCESSIBILITY_WINDOW_TTL_MS

            val hasValidatedForeground = installed && !prefs.trackingPaused && when {
                perms.usageAccessGranted -> engineState.isInstagramInForeground
                else -> hasRecentAccessibilityWindow
            }

            val evaluation = signalCoordinator.evaluateScrollSignal(
                sample = sample,
                isTrackingPaused = prefs.trackingPaused,
                isScreenInteractive = screenInteractive,
                hasValidatedForegroundSession = hasValidatedForeground,
                usageAccessConfirmed = perms.usageAccessGranted && engineState.isInstagramInForeground
            )

            var updatedAccCount = engineState.accessibilityEstimatedReelsToday
            var updatedSource = engineState.dailyEstimateSource
            var updatedConfidencePct = engineState.dailyConfidencePercent

            if (evaluation.assistedSignalIncrement > 0) {
                val result = persistAssistedScrollSignal(
                    timestampMillis = timestampMillis,
                    signalIncrement = evaluation.assistedSignalIncrement,
                    meanSignalConfidence = evaluation.meanAcceptedConfidence,
                    suppressedScrollEvents = evaluation.suppressedSignalsCount
                )
                updatedAccCount = result.accessibilityEstimatedReels
                updatedSource = result.lastEstimateSource
                updatedConfidencePct = result.detectionConfidencePercent
            }

            preferences.saveAccessibilityCoordinatorSnapshot(signalCoordinator.exportSnapshot(todayKey))

            _state.update {
                it.copy(
                    rawScrollSignalsObserved = evaluation.rawSignalsObserved,
                    suppressedScrollSignalsObserved = evaluation.suppressedSignalsCount,
                    accessibilityEstimatedReelsToday = updatedAccCount,
                    dailyConfidencePercent = updatedConfidencePct,
                    dailyEstimateSource = updatedSource,
                    activeWindowContext = evaluation.windowContext,
                    lastScrollDecision = evaluation.decision,
                    accessibilityEnabled = perms.accessibilityEnabled
                )
            }
            evaluation.decision
        }
    }

    private suspend fun persistAssistedScrollSignal(
        timestampMillis: Long,
        signalIncrement: Int,
        meanSignalConfidence: Float,
        suppressedScrollEvents: Int
    ): DailySourceSnapshot {
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(timestampMillis)
        val currentHour = Calendar.getInstance().apply { timeInMillis = timestampMillis }.get(Calendar.HOUR_OF_DAY)
        val snapshots = preferences.getDailySourceSnapshots().toMutableMap()
        val currentSnapshot = snapshots[dateKey] ?: DailySourceSnapshot(dateKey = dateKey)

        var updatedSnapshot = currentSnapshot

        database.withTransaction {
            val existingDaily = dao.getDailyByKeyOnce(dateKey)
            val reconciled = DailyTelemetryReconciler.applyAccessibilityEstimate(
                currentSnapshot = currentSnapshot,
                existingEntity = existingDaily,
                assistedEstimateIncrement = signalIncrement,
                currentHour = currentHour,
                nowMillis = timestampMillis,
                meanSignalConfidence = meanSignalConfidence,
                suppressedScrollEvents = suppressedScrollEvents
            )
            updatedSnapshot = reconciled.updatedSnapshot
            dao.upsertDaily(reconciled.dailyEntity)

            val existingHour = dao.getHourlyRowOnce(dateKey, currentHour)
            dao.upsertHourly(
                HourlyUsageEntity(
                    dateKey = dateKey,
                    hour = currentHour,
                    instagramForegroundSeconds = existingHour?.instagramForegroundSeconds ?: 0,
                    estimatedReelSeconds = existingHour?.estimatedReelSeconds ?: 0,
                    // Accessibility-assisted estimates go into reelsEstimated, NEVER reelsDetected.
                    reelsDetected = existingHour?.reelsDetected ?: 0,
                    reelsEstimated = (existingHour?.reelsEstimated ?: 0) + signalIncrement,
                    updatedAtMillis = timestampMillis,
                    syncState = SyncStatus.PENDING_UPLOAD.name
                )
            )
        }

        snapshots[dateKey] = updatedSnapshot
        preferences.saveDailySourceSnapshots(snapshots)
        return updatedSnapshot
    }

    suspend fun recordManualCheckIn(dateKey: String, addedSeconds: Int, addedReels: Int) {
        syncMutex.withLock {
            val snapshots = preferences.getDailySourceSnapshots().toMutableMap()
            val current = snapshots[dateKey] ?: DailySourceSnapshot(dateKey = dateKey)
            snapshots[dateKey] = DailyTelemetryReconciler.applyManualCheckIn(
                currentSnapshot = current,
                addedSeconds = addedSeconds,
                addedReels = addedReels
            )
            preferences.saveDailySourceSnapshots(snapshots)
        }
    }

    suspend fun onScreenLockStateChanged(
        isInteractive: Boolean,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        if (!isInteractive) {
            signalCoordinator.onForegroundSessionEnded()
            _state.update {
                it.copy(
                    isInstagramInForeground = false,
                    activeWindowContext = WindowScrollContext.UNKNOWN
                )
            }
        }
        if (PermissionStatusHelper.hasUsageAccess(appContext)) {
            syncUsageEvents(timestampMillis)
        }
    }

    suspend fun setTrackingPaused(paused: Boolean) {
        preferences.setTrackingPaused(paused)
        if (paused) {
            signalCoordinator.onForegroundSessionEnded()
        }
        refreshStatus()
    }

    suspend fun resetTrackingState() {
        syncMutex.withLock {
            lastAccessibilityWindowMillis = 0L
            hasHydratedCoordinator = false
            signalCoordinator.reset()
            preferences.clearDailySourceSnapshots()
            _state.update {
                it.copy(
                    isInstagramInForeground = false,
                    activeSessionStartMillis = 0L,
                    lastProcessedEventMillis = 0L,
                    lastSyncTimestampMillis = 0L,
                    rawScrollSignalsObserved = 0,
                    suppressedScrollSignalsObserved = 0,
                    accessibilityEstimatedReelsToday = 0,
                    dailyConfidencePercent = 0,
                    dailyEstimateSource = EstimateSource.NONE,
                    activeWindowContext = WindowScrollContext.UNKNOWN,
                    lastScrollDecision = null,
                    usedFallbackAggregate = false,
                    lastError = null
                )
            }
        }
        refreshStatus()
    }

    companion object {
        const val INITIAL_LOOKBACK_DAYS = 7
        const val OVERLAP_LOOKBACK_MS = 60_000L
        const val ACCESSIBILITY_WINDOW_TTL_MS = 60_000L

        @Volatile
        private var INSTANCE: ReelTrackingEngine? = null

        fun getInstance(context: Context): ReelTrackingEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReelTrackingEngine(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun resolveTrackingStatus(
            isInstagramInstalled: Boolean,
            isTrackingPaused: Boolean,
            usageAccessGranted: Boolean,
            accessibilityEnabled: Boolean,
            usedFallbackAggregate: Boolean
        ): TrackingStatus {
            return when {
                !isInstagramInstalled -> TrackingStatus.INSTAGRAM_NOT_INSTALLED
                isTrackingPaused -> TrackingStatus.TRACKING_PAUSED
                !usageAccessGranted -> TrackingStatus.PERMISSION_UNAVAILABLE
                usedFallbackAggregate -> TrackingStatus.ESTIMATED
                accessibilityEnabled -> TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE
                else -> TrackingStatus.USAGE_BASED
            }
        }
    }
}
