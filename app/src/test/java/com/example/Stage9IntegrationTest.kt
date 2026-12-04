package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ReelTelemetryDao
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.notifications.NotificationScheduler
import com.example.data.notifications.NotificationThresholdKey
import com.example.data.notifications.ReelMeterNotificationChannels
import com.example.data.notifications.ReelMeterNotificationManager
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.ReelMeterRepository
import com.example.data.sync.DeviceIdManager
import com.example.data.sync.DeviceTelemetryRemoteDataSource
import com.example.data.sync.ManualSyncCoordinator
import com.example.data.sync.TelemetrySyncRepository
import com.example.data.telemetry.AccessibilitySignalCoordinator
import com.example.data.telemetry.DailySourceSnapshot
import com.example.data.telemetry.DailyTelemetryReconciler
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.RawUsageSignal
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.ScrollSignalDecision
import com.example.data.telemetry.ScrollSignalSample
import com.example.data.telemetry.TelemetrySyncOutcome
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.data.telemetry.UsageSessionReconstructor
import com.example.data.telemetry.UsageSignalType
import com.example.data.telemetry.UsageTelemetryManager
import com.example.data.telemetry.WindowScrollContext
import com.example.data.telemetry.WindowStateSignal
import com.example.domain.intervention.InterventionPersistenceState
import com.example.domain.intervention.MindfulInterventionEngine
import com.example.domain.intervention.OverlayHiddenReason
import com.example.domain.intervention.OverlayLayoutRenderKey
import com.example.domain.intervention.OverlayVisibilityInput
import com.example.domain.intervention.ReelIslandDisplaySnapshot
import com.example.domain.intervention.ReelIslandVisibilityPolicy
import com.example.service.NotificationActionReceiver
import com.example.ui.navigation.NotificationRouteMapper
import com.example.ui.navigation.ReelMeterRoute
import com.example.ui.viewmodel.AnalyticsOperationalState
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.AnalyticsUiState
import com.example.ui.viewmodel.DashboardOperationalState
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.InsightFilter
import com.example.ui.viewmodel.InsightsOperationalState
import com.example.ui.viewmodel.InsightsUiState
import com.example.ui.viewmodel.OpportunityCostOperationalState
import com.example.ui.viewmodel.OpportunityCostUiState
import com.example.ui.viewmodel.OpportunityHorizon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage9IntegrationTest {

    private lateinit var context: Context
    private lateinit var database: ReelMeterDatabase
    private lateinit var dao: ReelTelemetryDao
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var repository: ReelMeterRepository
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() = runTest {
        context = ApplicationProvider.getApplicationContext()
        database = ReelMeterDatabase.getInstance(context)
        dao = database.telemetryDao()
        prefsRepo = UserPreferencesRepository(context)
        repository = ReelMeterRepository.getInstance(context)
        notificationManager = context.getSystemService(NotificationManager::class.java)

        clearAllTables()
        prefsRepo.resetAll()
        notificationManager.cancelAll()
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runCatching { WorkManager.getInstance(context) }.getOrElse {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    @After
    fun tearDown() = runTest {
        WorkManager.getInstance(context).cancelAllWork()
        notificationManager.cancelAll()
        clearAllTables()
        prefsRepo.resetAll()
        context.deleteDatabase("stage9_migration_integration.db")
    }

    private suspend fun clearAllTables() {
        dao.clearDaily()
        dao.clearSessions()
        dao.clearHourly()
        dao.clearCheckpoint()
    }

    private fun localMillis(
        year: Int,
        monthZeroBased: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private class RecordingRemoteDataSource(
        var failOnSessionId: String? = null,
        var failAll: Boolean = false
    ) : DeviceTelemetryRemoteDataSource {
        val uploadedDailyPaths = mutableListOf<String>()
        val uploadedSessionPaths = mutableListOf<String>()

        override suspend fun uploadDailyTelemetry(
            uid: String,
            deviceId: String,
            item: DailyTelemetryEntity
        ): Result<Unit> {
            if (failAll) return Result.failure(IOException("Offline network"))
            uploadedDailyPaths += "users/$uid/devices/$deviceId/daily_stats/${item.dateKey}"
            return Result.success(Unit)
        }

        override suspend fun uploadScrollSession(
            uid: String,
            deviceId: String,
            item: ScrollSessionEntity
        ): Result<Unit> {
            if (failAll || item.sessionId == failOnSessionId) {
                return Result.failure(IOException("Simulated upload failure for ${item.sessionId}"))
            }
            uploadedSessionPaths += "users/$uid/devices/$deviceId/sessions/${item.sessionId}"
            return Result.success(Unit)
        }
    }

    // -------------------------------------------------------------------------
    // 1. Fresh Install, Permission States & Instagram Uninstalled Transitions
    // -------------------------------------------------------------------------

    @Test
    fun permissionsAndInstagramPresence_propagateConsistentlyAcrossAllViewModelsAndPolicies() {
        val now = localMillis(2026, Calendar.DECEMBER, 2, 14, 0, 0)
        val prefs = UserPreferences()

        // Case A: Fresh install (all permissions denied, zero Room data)
        val deniedPerms = PermissionSnapshot(
            usageAccessGranted = false,
            overlayGranted = false,
            accessibilityEnabled = false,
            notificationPermissionGranted = false
        )
        val freshTracking = TrackingEngineState(
            isInstagramInstalled = true,
            usageAccessGranted = false
        )

        val dashFresh = DashboardUiState.buildState(
            prefs = prefs,
            permissions = deniedPerms,
            trackingState = freshTracking,
            today = null,
            allDaily = emptyList(),
            allHourly = emptyList(),
            sessions = emptyList(),
            lastSyncLabel = "Not synced",
            nowMillis = now
        )
        val analyticsFresh = AnalyticsUiState.buildState(
            range = AnalyticsRange.SEVEN_DAYS,
            selectedDayIndex = null,
            prefs = prefs,
            permissions = deniedPerms,
            trackingState = freshTracking,
            allDaily = emptyList(),
            allHourly = emptyList(),
            sessions = emptyList(),
            lastSyncLabel = "Not synced",
            nowMillis = now
        )
        val insightsFresh = InsightsUiState.buildState(
            filter = InsightFilter.ALL,
            prefs = prefs,
            permissions = deniedPerms,
            trackingState = freshTracking,
            allDaily = emptyList(),
            allHourly = emptyList(),
            sessions = emptyList(),
            lastSyncLabel = "Not synced",
            nowMillis = now
        )
        val oppFresh = OpportunityCostUiState.buildState(
            horizon = OpportunityHorizon.TODAY,
            variantIndex = 0,
            assumptions = com.example.domain.analytics.OpportunityCostAssumptions(),
            prefs = prefs,
            permissions = deniedPerms,
            trackingState = freshTracking,
            today = null,
            allDaily = emptyList(),
            allHourly = emptyList(),
            sessions = emptyList(),
            nowMillis = now
        )

        assertEquals(DashboardOperationalState.PERMISSION_REQUIRED, dashFresh.operationalState)
        assertEquals(AnalyticsOperationalState.PERMISSION_REQUIRED, analyticsFresh.operationalState)
        assertEquals(InsightsOperationalState.PERMISSION_REQUIRED, insightsFresh.operationalState)
        assertEquals(OpportunityCostOperationalState.PERMISSION_REQUIRED, oppFresh.operationalState)
        assertEquals(TrackingStatus.PERMISSION_UNAVAILABLE, dashFresh.trackingStatus)
        assertEquals(0, dashFresh.todayReels)

        // Case B: Usage Access granted, Overlay revoked -> tracking READY/EMPTY, Island stays disabled
        val usageOnlyPerms = deniedPerms.copy(usageAccessGranted = true)
        val islandWhenOverlayRevoked = ReelIslandVisibilityPolicy.evaluate(
            OverlayVisibilityInput(
                reelIslandEnabled = true,
                overlayPermissionGranted = false,
                usageAccessGranted = true,
                isInstagramInstalled = true,
                isTrackingPaused = false,
                isInstagramInForeground = true,
                isScreenInteractive = true,
                isKeyguardLocked = false
            )
        )
        assertFalse(islandWhenOverlayRevoked.shouldKeepServiceRunning)
        assertFalse(islandWhenOverlayRevoked.shouldShowOverlay)
        assertEquals(OverlayHiddenReason.OVERLAY_PERMISSION_REVOKED, islandWhenOverlayRevoked.hiddenReason)

        // Case C: Instagram uninstalled -> reflected honestly everywhere
        val dashNoIg = DashboardUiState.buildState(
            prefs = prefs,
            permissions = usageOnlyPerms.copy(overlayGranted = true),
            trackingState = TrackingEngineState(isInstagramInstalled = false, usageAccessGranted = true),
            today = null,
            allDaily = emptyList(),
            allHourly = emptyList(),
            sessions = emptyList(),
            lastSyncLabel = "Just now",
            nowMillis = now
        )
        assertEquals(DashboardOperationalState.INSTAGRAM_NOT_INSTALLED, dashNoIg.operationalState)
        assertEquals(TrackingStatus.INSTAGRAM_NOT_INSTALLED, dashNoIg.trackingStatus)
    }

    // -------------------------------------------------------------------------
    // 2. End-to-End Tracking + Accessibility Navigation + Noise Filtering
    // -------------------------------------------------------------------------

    @Test
    fun trackingPipeline_separatesReelsNavigationFromFeedStoriesCommentsAppSwitchAndShutdown() = runTest {
        val igPkg = UsageTelemetryManager.INSTAGRAM_PACKAGE
        val t0 = localMillis(2026, Calendar.DECEMBER, 2, 19, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(t0)

        // Step A: UsageEvents with app switching, screen lock, and device shutdown
        val rawSignals = listOf(
            // Session 1: 4 minutes on Instagram, interrupted by Chrome for 3 minutes
            RawUsageSignal(igPkg, "com.instagram.mainactivity.MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, t0),
            RawUsageSignal(igPkg, null, UsageSignalType.INSTAGRAM_BACKGROUND, t0 + 180_000L),
            RawUsageSignal("com.android.chrome", "Main", UsageSignalType.OTHER_APP_FOREGROUND, t0 + 185_000L),
            // Session 2: 2m30s until device shutdown
            RawUsageSignal(igPkg, "com.instagram.mainactivity.MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, t0 + 365_000L),
            RawUsageSignal("android", null, UsageSignalType.DEVICE_SHUTDOWN, t0 + 515_000L)
        )
        val recon = UsageSessionReconstructor.reconstruct(
            rawSignals = rawSignals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = t0 + 520_000L
        )
        assertEquals(2, recon.sessions.size)
        assertEquals(330, recon.totalInstagramForegroundSeconds) // 180s + 150s
        assertFalse(recon.isInstagramCurrentlyForeground)
        assertTrue(recon.sessions.all { it.reelsDetected == 0 })

        // Step B: Simulate observed Accessibility interaction mix inside fullscreen Reel session:
        //  - 4 genuine paced vertical transitions (~7s apart) -> anchor + 3 accepted transitions
        //  - 2 sub-650ms echo duplicates -> ignored
        //  - 2 horizontal Stories/Explore carousels -> ignored
        //  - 2 comment BottomSheet scrolls -> ignored + resets baseline dwell on close
        //  - 2 rapid scroll bursts (<4s dwell) -> ignored
        val coordinator = AccessibilitySignalCoordinator()
        coordinator.onWindowStateChanged(WindowStateSignal(t0, "com.instagram.mainactivity.MainActivity", isFullScreen = true, windowId = 1))

        val a1 = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 2_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 0, 1, 10, 0, 0, 0, 900), false, true, true)
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, a1.decision) // Anchor

        val dEcho = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 2_200L, "androidx.viewpager2.widget.ViewPager2", true, 1, 0, 1, 10, 0, 0, 0, 0), false, true, true)
        assertEquals(ScrollSignalDecision.IGNORED_DUPLICATE_EVENT, dEcho.decision)

        val a2 = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 9_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 1, 2, 10, 0, 1080, 0, 1080), false, true, true)
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, a2.decision)

        val dFast = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 11_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 2, 3, 10, 0, 2160, 0, 1080), false, true, true)
        assertEquals(ScrollSignalDecision.IGNORED_COOLDOWN_DEBOUNCED, dFast.decision)

        val a3 = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 17_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 3, 4, 10, 0, 3240, 0, 1080), false, true, true)
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, a3.decision)

        val dHorizontal = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 25_000L, "androidx.recyclerview.widget.RecyclerView", true, 1, -1, -1, -1, 450, 3240, 450, 0), false, true, true)
        assertEquals(ScrollSignalDecision.IGNORED_HORIZONTAL_SCROLL, dHorizontal.decision)

        // Open comment sheet
        assertEquals(
            WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG,
            coordinator.onWindowStateChanged(WindowStateSignal(t0 + 28_000L, "com.instagram.comments.CommentBottomSheetDialog", isFullScreen = false, windowId = 2))
        )
        val dComment = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 35_000L, "androidx.recyclerview.widget.RecyclerView", false, 2, 0, 5, 25, 0, 600, 0, 600), false, true, true)
        assertEquals(ScrollSignalDecision.IGNORED_OVERLAY_CONTEXT, dComment.decision)

        // Return from comments -> must re-anchor rather than false-positive increment!
        coordinator.onWindowStateChanged(WindowStateSignal(t0 + 40_000L, "com.instagram.mainactivity.MainActivity", isFullScreen = true, windowId = 1))
        val reAnchor = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 48_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 4, 5, 10, 0, 4320, 0, 1080), false, true, true)
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, reAnchor.decision)

        val a4 = coordinator.evaluateScrollSignal(ScrollSignalSample(t0 + 56_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 5, 6, 10, 0, 5400, 0, 1080), false, true, true)
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, a4.decision)

        // Reconcile into Room daily + snapshot
        val accStats = coordinator.currentStats()
        assertEquals(3, accStats.acceptedConfidenceCount)
        assertEquals(4, accStats.suppressedSignalsCount)

        var snapshot = DailySourceSnapshot(dateKey = dateKey)
        var dailyEntity: DailyTelemetryEntity? = null
        repeat(accStats.acceptedConfidenceCount) { idx ->
            val accResult = DailyTelemetryReconciler.applyAccessibilityEstimate(
                currentSnapshot = snapshot,
                existingEntity = dailyEntity,
                assistedEstimateIncrement = 1,
                currentHour = 19,
                nowMillis = t0 + (idx + 1) * 10_000L,
                meanSignalConfidence = accStats.meanAcceptedConfidence,
                suppressedScrollEvents = accStats.suppressedSignalsCount
            )
            snapshot = accResult.updatedSnapshot
            dailyEntity = accResult.dailyEntity
        }
        val finalMerged = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = snapshot,
            existingEntity = dailyEntity,
            eventDelta = recon.dailyDeltas.single(),
            observedDailyAggregateSeconds = null,
            peakHour = 19,
            newCheckpointMillis = recon.newCheckpointMillis,
            nowMillis = t0 + 520_000L,
            suppressedScrollEvents = accStats.suppressedSignalsCount,
            meanSignalConfidence = accStats.meanAcceptedConfidence
        )
        dao.upsertDaily(finalMerged.dailyEntity)
        dao.upsertSessions(recon.sessions)

        val savedDaily = dao.getDailyByKeyOnce(dateKey)!!
        assertEquals(0, savedDaily.reelsDetected) // NEVER promotes estimate to verified!
        assertTrue(savedDaily.reelsEstimated > 0)
        assertEquals(TelemetryAccuracyTier.SIGNAL_ASSISTED.name, savedDaily.accuracyTier)
        assertTrue(savedDaily.detectionConfidencePercent in 55..90)
        assertEquals(4, savedDaily.suppressedScrollEvents)
    }

    // -------------------------------------------------------------------------
    // 3. Midnight Rollover & Reactive Repository Today Observation
    // -------------------------------------------------------------------------

    @Test
    fun repositoryObserveTodayTelemetry_updatesAcrossMidnightWithoutProcessRestart() = runTest {
        val todayKey = TelemetryDateUtils.todayDateKey()
        val yesterdayKey = TelemetryDateUtils.dateKeyDaysAgo(1)

        // Persist both yesterday and today rows
        dao.upsertDaily(
            TelemetryDateUtils.emptyDailyRow(yesterdayKey).copy(
                instagramForegroundSeconds = 2400,
                reelsEstimated = 65
            )
        )
        dao.upsertDaily(
            TelemetryDateUtils.emptyDailyRow(todayKey).copy(
                instagramForegroundSeconds = 600,
                reelsEstimated = 18
            )
        )

        // Reactive observeTodayTelemetry must resolve strictly to todayKey even after querying
        val observedToday = repository.observeTodayTelemetry().first()
        assertNotNull(observedToday)
        assertEquals(todayKey, observedToday?.dateKey)
        assertEquals(18, observedToday?.reelsEstimated)

        // UsageSessionReconstructor midnight split also divides session cleanly across days
        val dec1Late = localMillis(2026, Calendar.DECEMBER, 1, 23, 57, 0)
        val dec2Early = localMillis(2026, Calendar.DECEMBER, 2, 0, 4, 0)
        val split = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(UsageTelemetryManager.INSTAGRAM_PACKAGE, signalType = UsageSignalType.INSTAGRAM_FOREGROUND, timestampMillis = dec1Late),
                RawUsageSignal(UsageTelemetryManager.INSTAGRAM_PACKAGE, signalType = UsageSignalType.INSTAGRAM_BACKGROUND, timestampMillis = dec2Early)
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = dec2Early + 1_000L
        )
        assertEquals(2, split.dailyDeltas.size)
        assertEquals(180, split.dailyDeltas.first { it.dateKey == "2026-12-01" }.instagramForegroundSeconds)
        assertEquals(240, split.dailyDeltas.first { it.dateKey == "2026-12-02" }.instagramForegroundSeconds)
    }

    // -------------------------------------------------------------------------
    // 4. Reel Island Policy + Mindful Intervention + Notification Integration
    // -------------------------------------------------------------------------

    @Test
    fun reelIsland_mindfulIntervention_andNotifications_integrateAcrossPauseLockAndCooldown() = runTest {
        val zone = TimeZone.getTimeZone("UTC")
        val now = localMillis(2026, Calendar.DECEMBER, 2, 20, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(now, zone)

        prefsRepo.updateQuota(reelQuota = 100, minuteQuota = 120)
        prefsRepo.setSoftFriction(true)
        prefsRepo.setQuotaAlertsEnabled(true)
        prefsRepo.setMindfulRemindersEnabled(true)

        val todayRow = TelemetryDateUtils.emptyDailyRow(dateKey).copy(
            instagramForegroundSeconds = 2700,
            estimatedReelSeconds = 1800,
            reelsDetected = 0,
            reelsEstimated = 85,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            detectionConfidencePercent = 82
        )
        dao.upsertDaily(todayRow)

        val activeEngineState = TrackingEngineState(
            trackingStatus = TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE,
            isInstagramInstalled = true,
            usageAccessGranted = true,
            overlayGranted = true,
            accessibilityEnabled = true,
            isTrackingPaused = false,
            isInstagramInForeground = true,
            activeSessionStartMillis = now - (25 * 60_000L),
            dailyConfidencePercent = 82
        )

        // 1. Visibility policy allows overlay ONLY when interactive + unlocked + IG foreground
        val visibleDecision = ReelIslandVisibilityPolicy.evaluate(
            OverlayVisibilityInput(
                reelIslandEnabled = true,
                overlayPermissionGranted = true,
                usageAccessGranted = true,
                isInstagramInstalled = true,
                isTrackingPaused = false,
                isInstagramInForeground = true,
                isScreenInteractive = true,
                isKeyguardLocked = false
            )
        )
        assertTrue(visibleDecision.shouldShowOverlay)

        // Screen lock / background / pause detaches overlay cleanly
        assertEquals(
            OverlayHiddenReason.KEYGUARD_LOCKED,
            ReelIslandVisibilityPolicy.evaluate(
                OverlayVisibilityInput(true, true, true, true, false, true, true, isKeyguardLocked = true)
            ).hiddenReason
        )
        assertEquals(
            OverlayHiddenReason.TRACKING_PAUSED,
            ReelIslandVisibilityPolicy.evaluate(
                OverlayVisibilityInput(true, true, true, true, isTrackingPaused = true, true, true, false)
            ).hiddenReason
        )

        // 2. Display snapshot + intervention agree with NotificationManager (shared MindfulInterventionEngine)
        val prefs = prefsRepo.preferencesFlow.first()
        val display = ReelIslandDisplaySnapshot.from(todayRow, prefs, activeEngineState)
        assertTrue(display.isEstimated)
        assertTrue(display.countBreakdownLabel.contains("~85"))

        val notifDecision1 = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = now, timeZone = zone)
        assertEquals(1, notifDecision1.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_80, notifDecision1.notificationsToPost.first().thresholdKey)

        // Schedule periodic notification monitor worker (battery-not-low, distinct from cloud sync)
        NotificationScheduler.syncMonitoringSchedule(context, prefs, hasNotificationPermission = true)
        val workerInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(NotificationScheduler.UNIQUE_MONITOR_WORK_NAME).get()
        assertEquals(1, workerInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, workerInfos.single().state)

        // Repeat notification evaluation same day deduplicates QUOTA_80 cleanly
        val notifDecision2 = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = now + 60_000L, timeZone = zone)
        assertTrue(notifDecision2.notificationsToPost.none { it.thresholdKey == NotificationThresholdKey.QUOTA_80 })

        // Verify intentional continue cooldown suppresses both overlay intervention and mindful notifications
        prefsRepo.recordIntentionalContinue(
            tierIndex = display.tierIndex,
            sessionStartMillis = activeEngineState.activeSessionStartMillis,
            cooldownUntilMillis = now + 900_000L
        )
        val persistedCooldown = prefsRepo.interventionStateFlow.first()
        val overlayEval = MindfulInterventionEngine.evaluate(
            today = todayRow,
            prefs = prefs,
            engineState = activeEngineState,
            persistence = persistedCooldown,
            nowMillis = now + 120_000L
        )
        assertFalse(overlayEval.shouldShowPrompt)

        // Verify deep-link route mapping handles both live & cold start Extras
        assertEquals(ReelMeterRoute.Analytics, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_ANALYTICS))
        assertEquals(ReelMeterRoute.Home, NotificationRouteMapper.resolveTargetRoute(null))
    }

    // -------------------------------------------------------------------------
    // 5. End-to-End Offline Room + Atomic Check-In + Device-Scoped Cloud Sync
    // -------------------------------------------------------------------------

    @Test
    fun offlineRoom_atomicManualCheckIn_andDeviceScopedCloudSync_recoverReliably() = runTest {
        val todayKey = TelemetryDateUtils.todayDateKey()

        // Step A: Atomic manual check-in updates Room + notification check cleanly
        repository.logQuickSession(reels = 10, minutes = 8)
        val afterManual = dao.getDailyByKeyOnce(todayKey)!!
        assertEquals(10, afterManual.reelsDetected)
        assertEquals(480, afterManual.instagramForegroundSeconds)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, afterManual.syncState)
        assertEquals(1, dao.observeActiveSessions().first().size)

        val remote = RecordingRemoteDataSource(failAll = true)
        var activeUid: String? = "uid_stage9_user"
        val syncRepo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { activeUid },
            deviceIdProvider = { DeviceIdManager.getOrCreateDeviceId(context) },
            remoteDataSourceProvider = { remote }
        )
        val coordinator = ManualSyncCoordinator()

        // Step B: Manual sync while offline -> refreshes telemetry, enqueues cloud sync, Room remains intact
        var enqueuedCount = 0
        val manualOutcome = coordinator.syncTelemetryThenEnqueueCloud(
            refreshTelemetry = {
                TelemetrySyncOutcome(
                    trackingStatus = TrackingStatus.USAGE_BASED,
                    syncedFromSystem = true,
                    reconstructedSessionsCount = 0,
                    instagramForegroundMinutesToday = 8,
                    estimatedReelsToday = 0,
                    message = "Synced local Room"
                )
            },
            hasPendingUploads = { repository.hasPendingCloudUploads() },
            enqueueCloudSync = { enqueuedCount++ }
        )
        assertTrue(manualOutcome.success)
        assertEquals(1, enqueuedCount)

        // Worker runs while offline -> fails safely, Room still holds all telemetry & PENDING_UPLOAD
        val offlineSync = syncRepo.syncPendingTelemetry()
        assertFalse(offlineSync.success)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, dao.getDailyByKeyOnce(todayKey)?.syncState)
        assertEquals(10, dao.getDailyByKeyOnce(todayKey)?.reelsDetected)

        // Step C: Network restored -> uploads to device-scoped path and marks SYNCED
        remote.failAll = false
        val deviceId = DeviceIdManager.getOrCreateDeviceId(context)
        val onlineSync = syncRepo.syncPendingTelemetry()
        assertTrue(onlineSync.success)
        assertEquals(1, onlineSync.uploadedDailyCount)
        assertEquals(1, onlineSync.uploadedSessionCount)
        assertEquals(
            listOf("users/uid_stage9_user/devices/$deviceId/daily_stats/$todayKey"),
            remote.uploadedDailyPaths
        )
        assertEquals(SyncStatus.SYNCED.name, dao.getDailyByKeyOnce(todayKey)?.syncState)

        // Step D: Sign out mid-sync or before sync never deletes local Room telemetry
        dao.upsertDaily(afterManual.copy(reelsDetected = 15, syncState = SyncStatus.PENDING_UPLOAD.name))
        activeUid = null
        val signedOutSync = syncRepo.syncPendingTelemetry()
        assertFalse(signedOutSync.success)
        assertEquals(15, dao.getDailyByKeyOnce(todayKey)?.reelsDetected)
    }

    // -------------------------------------------------------------------------
    // 6. Room Migration 2 -> 3 Integrity Under Stage 9 Validation
    // -------------------------------------------------------------------------

    @Test
    fun roomMigration2To3_preservesHistoricalSessionsAndDailyRowsWithoutPromotion() = runTest {
        val dbName = "stage9_migration_integration.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `daily_telemetry` (
                                `dateKey` TEXT NOT NULL,
                                `dayEpochMillis` INTEGER NOT NULL,
                                `dateLabel` TEXT NOT NULL,
                                `shortDay` TEXT NOT NULL,
                                `fullDayName` TEXT NOT NULL,
                                `instagramForegroundSeconds` INTEGER NOT NULL,
                                `estimatedReelSeconds` INTEGER NOT NULL,
                                `reelsDetected` INTEGER NOT NULL,
                                `reelsEstimated` INTEGER NOT NULL,
                                `accuracyTier` TEXT NOT NULL,
                                `sessionsCount` INTEGER NOT NULL,
                                `longestSessionSeconds` INTEGER NOT NULL,
                                `peakHour` INTEGER NOT NULL,
                                `peakTimeLabel` TEXT NOT NULL,
                                `lastProcessedEventMillis` INTEGER NOT NULL,
                                `syncState` TEXT NOT NULL,
                                `lastSyncedAtMillis` INTEGER,
                                `updatedAtMillis` INTEGER NOT NULL,
                                PRIMARY KEY(`dateKey`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `hourly_usage` (
                                `dateKey` TEXT NOT NULL,
                                `hour` INTEGER NOT NULL,
                                `instagramForegroundSeconds` INTEGER NOT NULL,
                                `estimatedReelSeconds` INTEGER NOT NULL,
                                `reelsDetected` INTEGER NOT NULL,
                                `reelsEstimated` INTEGER NOT NULL,
                                `updatedAtMillis` INTEGER NOT NULL,
                                `syncState` TEXT NOT NULL,
                                PRIMARY KEY(`dateKey`, `hour`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `scroll_sessions` (
                                `sessionId` TEXT NOT NULL,
                                `dateKey` TEXT NOT NULL,
                                `startTimeMillis` INTEGER NOT NULL,
                                `endTimeMillis` INTEGER NOT NULL,
                                `instagramForegroundSeconds` INTEGER NOT NULL,
                                `estimatedReelSeconds` INTEGER NOT NULL,
                                `reelsDetected` INTEGER NOT NULL,
                                `reelsEstimated` INTEGER NOT NULL,
                                `accuracyTier` TEXT NOT NULL,
                                `source` TEXT NOT NULL,
                                `category` TEXT NOT NULL,
                                `syncState` TEXT NOT NULL,
                                `updatedAtMillis` INTEGER NOT NULL,
                                `deleted` INTEGER NOT NULL,
                                PRIMARY KEY(`sessionId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `telemetry_checkpoint` (
                                `id` TEXT NOT NULL,
                                `lastProcessedUsageEventMillis` INTEGER NOT NULL,
                                `lastCloudSyncMillis` INTEGER,
                                `lastSyncStatus` TEXT NOT NULL,
                                `lastSyncError` TEXT,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO `daily_telemetry` VALUES (
                                '2026-11-29', 1764374400000, 'Sun, Nov 29', 'S', 'Sunday',
                                2100, 1365, 0, 52, 'USAGE_ESTIMATE', 4, 900, 20, '8:00 PM',
                                1764450000000, 'PENDING_UPLOAD', NULL, 1764450000000
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, ReelMeterDatabase::class.java, dbName)
            .addMigrations(ReelMeterDatabase.MIGRATION_1_2, ReelMeterDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val row = migratedDb.telemetryDao().getDailyByKeyOnce("2026-11-29")
            assertNotNull(row)
            assertEquals(0, row?.reelsDetected)
            assertEquals(52, row?.reelsEstimated)
            assertEquals(0, row?.accessibilityEstimatedReels)
            assertEquals(0, row?.detectionConfidencePercent)
            assertEquals(SyncStatus.PENDING_UPLOAD.name, row?.syncState)
        } finally {
            migratedDb.close()
        }
    }
}
