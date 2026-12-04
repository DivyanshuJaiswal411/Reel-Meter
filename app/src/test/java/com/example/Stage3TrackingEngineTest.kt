package com.example

import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.AccessibilitySignalCoordinator
import com.example.data.telemetry.DailySourceSnapshot
import com.example.data.telemetry.DailyTelemetryDelta
import com.example.data.telemetry.DailyTelemetryReconciler
import com.example.data.telemetry.EstimateSource
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.RawUsageSignal
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.ScrollSignalDecision
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.data.telemetry.UsageSignalType
import com.example.data.telemetry.UsageSessionReconstructor
import com.example.data.telemetry.UsageTelemetryManager
import com.example.ui.viewmodel.ReelMeterUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Stage3TrackingEngineTest {

    private val igPkg = UsageTelemetryManager.INSTAGRAM_PACKAGE

    private fun localTimeMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long {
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

    @Test
    fun `foreground and background reconstruction handles screen lock and internal activity transitions`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 14, 0, 0)
        val signals = listOf(
            // Activity A opens, then Activity B opens inside IG before A pauses/stops, then screen locks at +120s
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
            RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 20_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 20_500L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_STOPPED, base + 21_000L),
            RawUsageSignal("android", null, UsageSignalType.SCREEN_NON_INTERACTIVE, base + 120_000L),
            // Delayed background event after screen off must NOT extend session duration
            RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 600_000L)
        )

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = signals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 700_000L
        )

        assertEquals(1, result.sessions.size)
        assertEquals(120, result.totalInstagramForegroundSeconds)
        assertEquals(base + 120_000L, result.sessions.first().endTimeMillis)
        assertFalse(result.isInstagramCurrentlyForeground)
        assertEquals(0L, result.openSessionStartMillis)
    }

    @Test
    fun `rapid app switching excludes time spent in other apps`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 15, 0, 0)
        val signals = listOf(
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
            // User switches to Chrome at +30s (no IG background emitted yet)
            RawUsageSignal("com.android.chrome", "Main", UsageSignalType.OTHER_APP_FOREGROUND, base + 30_000L),
            // Returns to IG 10s later for another 40s
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 40_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 80_000L)
        )

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = signals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 90_000L
        )

        assertEquals(2, result.sessions.size)
        assertEquals(70, result.totalInstagramForegroundSeconds)
        assertEquals(30, result.sessions[0].instagramForegroundSeconds)
        assertEquals(40, result.sessions[1].instagramForegroundSeconds)
    }

    @Test
    fun `duplicate and stale checkpoint events are ignored without double counting`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 16, 0, 0)
        val checkpoint = base + 50_000L
        val signals = listOf(
            // Stale event <= checkpoint
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, checkpoint),
            // Duplicate valid events after checkpoint
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 60_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 60_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 120_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 120_000L)
        )

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = signals,
            checkpointMillis = checkpoint,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 150_000L
        )

        assertEquals(1, result.sessions.size)
        assertEquals(60, result.totalInstagramForegroundSeconds)
        assertEquals(4, result.skippedDuplicateOrStaleCount)
        assertEquals(base + 120_000L, result.newCheckpointMillis)
    }

    @Test
    fun `out of order events are sorted deterministically before session reconstruction`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 17, 0, 0)
        val signals = listOf(
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 90_000L),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 30_000L)
        )

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = signals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 100_000L
        )

        assertEquals(1, result.sessions.size)
        assertEquals(60, result.totalInstagramForegroundSeconds)
    }

    @Test
    fun `midnight boundary splits session across consecutive days and hourly buckets`() {
        val start = localTimeMillis(2026, Calendar.OCTOBER, 24, 23, 50, 0)
        val end = localTimeMillis(2026, Calendar.OCTOBER, 25, 0, 10, 0)
        val signals = listOf(
            RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_FOREGROUND, start),
            RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_BACKGROUND, end)
        )

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = signals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = end + 1_000L
        )

        assertEquals(2, result.dailyDeltas.size)
        assertEquals("2026-10-24", result.dailyDeltas[0].dateKey)
        assertEquals("2026-10-25", result.dailyDeltas[1].dateKey)
        assertEquals(600, result.dailyDeltas[0].instagramForegroundSeconds)
        assertEquals(600, result.dailyDeltas[1].instagramForegroundSeconds)
        assertEquals(1200, result.totalInstagramForegroundSeconds)

        assertEquals(2, result.hourlyDeltas.size)
        assertEquals("2026-10-24" to 23, result.hourlyDeltas[0].dateKey to result.hourlyDeltas[0].hour)
        assertEquals(600, result.hourlyDeltas[0].instagramForegroundSeconds)
        assertEquals("2026-10-25" to 0, result.hourlyDeltas[1].dateKey to result.hourlyDeltas[1].hour)
        assertEquals(600, result.hourlyDeltas[1].instagramForegroundSeconds)
    }

    @Test
    fun `process restart and checkpoint recovery preserve in-progress session without double counting`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 18, 0, 0)

        // Sync #1 before process restart: IG opened, not yet closed
        val batch1 = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 10_000L)
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 40_000L
        )

        assertTrue(batch1.isInstagramCurrentlyForeground)
        assertEquals(base + 10_000L, batch1.openSessionStartMillis)
        assertEquals(base + 10_000L, batch1.newCheckpointMillis)
        assertEquals(0, batch1.sessions.size)

        // Process restarts and reads persisted checkpoint + openSessionStartMillis.
        // Overlap lookback re-delivers the old FG event plus the new BG event.
        val batch2 = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 10_000L),
                RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 100_000L)
            ),
            checkpointMillis = batch1.newCheckpointMillis,
            initialOpenSessionStartMillis = batch1.openSessionStartMillis,
            queryEndMillis = base + 120_000L
        )

        assertFalse(batch2.isInstagramCurrentlyForeground)
        assertEquals(0L, batch2.openSessionStartMillis)
        assertEquals(1, batch2.sessions.size)
        assertEquals(90, batch2.totalInstagramForegroundSeconds)
        assertEquals(base + 100_000L, batch2.newCheckpointMillis)
    }

    @Test
    fun `missing close event across multi-hour gap is defensively capped`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 22, 0, 0)
        val nextMorning = base + 9 * 3_600_000L

        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
                RawUsageSignal("com.android.launcher", null, UsageSignalType.OTHER_APP_FOREGROUND, nextMorning)
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = nextMorning + 1_000L
        )

        assertEquals(1, result.sessions.size)
        assertEquals(
            (UsageSessionReconstructor.ORPHAN_SESSION_CAP_MS / 1000L).toInt(),
            result.totalInstagramForegroundSeconds
        )
    }

    @Test
    fun `instagram foreground duration stays separate from estimated reel time and counts`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 19, 0, 0)
        val result = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                // 10s quick peek -> too short to estimate Reels watched
                RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
                RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 10_000L),
                // 100s active session -> 65s estimated Reels, ~3 estimated Reels
                RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base + 60_000L),
                RawUsageSignal(igPkg, "ReelsActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 160_000L)
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 180_000L
        )

        assertEquals(2, result.sessions.size)
        assertEquals(10, result.sessions[0].instagramForegroundSeconds)
        assertEquals(0, result.sessions[0].reelsEstimated)
        assertEquals(0, result.sessions[0].reelsDetected)

        assertEquals(110, result.totalInstagramForegroundSeconds)
        assertTrue(result.totalEstimatedReelSeconds < result.totalInstagramForegroundSeconds)
        assertTrue(result.totalEstimatedReelSeconds > 0)
        assertTrue(result.totalReelsEstimated > 0)
        assertEquals(0, result.sessions.sumOf { it.reelsDetected })
    }

    @Test
    fun `transparent tracking states accurately reflect missing permissions, missing instagram, and pause`() {
        assertEquals(
            TrackingStatus.PERMISSION_UNAVAILABLE,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = true,
                isTrackingPaused = false,
                usageAccessGranted = false,
                accessibilityEnabled = true,
                usedFallbackAggregate = false
            )
        )

        assertEquals(
            TrackingStatus.INSTAGRAM_NOT_INSTALLED,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = false,
                isTrackingPaused = false,
                usageAccessGranted = true,
                accessibilityEnabled = true,
                usedFallbackAggregate = false
            )
        )

        assertEquals(
            TrackingStatus.TRACKING_PAUSED,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = true,
                isTrackingPaused = true,
                usageAccessGranted = true,
                accessibilityEnabled = true,
                usedFallbackAggregate = false
            )
        )

        assertEquals(
            TrackingStatus.USAGE_BASED,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = true,
                isTrackingPaused = false,
                usageAccessGranted = true,
                accessibilityEnabled = false,
                usedFallbackAggregate = false
            )
        )

        assertEquals(
            TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = true,
                isTrackingPaused = false,
                usageAccessGranted = true,
                accessibilityEnabled = true,
                usedFallbackAggregate = false
            )
        )

        assertEquals(
            TrackingStatus.ESTIMATED,
            ReelTrackingEngine.resolveTrackingStatus(
                isInstagramInstalled = true,
                isTrackingPaused = false,
                usageAccessGranted = true,
                accessibilityEnabled = false,
                usedFallbackAggregate = true
            )
        )

        val uiMissingIg = ReelMeterUiState(
            permissions = PermissionSnapshot(usageAccessGranted = true, overlayGranted = true, accessibilityEnabled = true),
            trackingState = TrackingEngineState(isInstagramInstalled = false),
            preferences = UserPreferences(trackingPaused = false)
        )
        assertEquals(TrackingStatus.INSTAGRAM_NOT_INSTALLED, uiMissingIg.trackingStatus)

        assertFalse(TelemetryAccuracyTier.SIGNAL_ASSISTED.label.contains("High Accuracy", ignoreCase = true))
        assertFalse(TelemetryAccuracyTier.SIGNAL_ASSISTED.label.contains("Exact", ignoreCase = true))
        assertTrue(TelemetryAccuracyTier.SIGNAL_ASSISTED.isEstimatedOnly)
    }

    @Test
    fun `accessibility scroll events do not automatically translate into confirmed reel counts`() {
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = 1_000_000L

        // 1. Scroll outside validated Instagram foreground session -> 0 increment
        val outsideSession = coordinator.evaluateScrollSignal(
            timestampMillis = t0,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = false
        )
        assertEquals(ScrollSignalDecision.IGNORED_NO_FOREGROUND_SESSION, outsideSession.decision)
        assertEquals(0, outsideSession.assistedSignalIncrement)

        // 2. Scroll while screen is off -> 0 increment
        val screenOff = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 1_000L,
            isTrackingPaused = false,
            isScreenInteractive = false,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_SCREEN_NON_INTERACTIVE, screenOff.decision)
        assertEquals(0, screenOff.assistedSignalIncrement)

        // 3. First valid scroll in session establishes cadence ONLY -> 0 increment (no 1:1 raw count)
        val firstScroll = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 5_000L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, firstScroll.decision)
        assertEquals(0, firstScroll.assistedSignalIncrement)

        // 4. Rapid burst (< 4s) simulating comments/feed scroll -> debounced, 0 increment
        val rapidBurst1 = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 6_200L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        val rapidBurst2 = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 7_800L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_COOLDOWN_DEBOUNCED, rapidBurst1.decision)
        assertEquals(ScrollSignalDecision.IGNORED_COOLDOWN_DEBOUNCED, rapidBurst2.decision)
        assertEquals(0, rapidBurst1.assistedSignalIncrement)
        assertEquals(0, rapidBurst2.assistedSignalIncrement)

        // 5. Paced transition after dwell threshold (>= 4s) -> 1 assisted signal increment
        val pacedNext = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 12_000L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, pacedNext.decision)
        assertEquals(1, pacedNext.assistedSignalIncrement)

        // 6. When paused -> ignored, 0 increment
        val paused = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 20_000L,
            isTrackingPaused = true,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_TRACKING_PAUSED, paused.decision)
        assertEquals(0, paused.assistedSignalIncrement)
    }

    @Test
    fun `paced accessibility scroll signal never increments confirmed reelsDetected and writes identifiable estimate`() {
        val dateKey = "2026-10-24"
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = localTimeMillis(2026, Calendar.OCTOBER, 24, 20, 0, 0)

        // First paced scroll establishes cadence (0 increment)
        val first = coordinator.evaluateScrollSignal(
            timestampMillis = t0,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(0, first.assistedSignalIncrement)

        // Second & third paced scrolls (> 4s apart) emit assisted estimate increments
        val second = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 6_000L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        val third = coordinator.evaluateScrollSignal(
            timestampMillis = t0 + 13_000L,
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, second.decision)
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, third.decision)

        val step1 = DailyTelemetryReconciler.applyAccessibilityEstimate(
            currentSnapshot = DailySourceSnapshot(dateKey = dateKey),
            existingEntity = null,
            assistedEstimateIncrement = second.assistedSignalIncrement,
            currentHour = 20,
            nowMillis = t0 + 6_000L
        )
        val step2 = DailyTelemetryReconciler.applyAccessibilityEstimate(
            currentSnapshot = step1.updatedSnapshot,
            existingEntity = step1.dailyEntity,
            assistedEstimateIncrement = third.assistedSignalIncrement,
            currentHour = 20,
            nowMillis = t0 + 13_000L
        )

        // Confirmed detections MUST remain 0; estimates live in reelsEstimated with identifiable source
        assertEquals(0, step2.dailyEntity.reelsDetected)
        assertEquals(2, step2.dailyEntity.reelsEstimated)
        assertEquals(2, step2.updatedSnapshot.accessibilityEstimatedReels)
        assertEquals(EstimateSource.ACCESSIBILITY_SIGNAL_ESTIMATE, step2.updatedSnapshot.lastEstimateSource)
        assertEquals(TelemetryAccuracyTier.SIGNAL_ASSISTED.name, step2.dailyEntity.accuracyTier)
        assertEquals("Accessibility-Assisted Estimate", TelemetryAccuracyTier.SIGNAL_ASSISTED.label)
    }

    @Test
    fun `repeated synchronization never increases same day usage without new underlying activity`() {
        val base = localTimeMillis(2026, Calendar.OCTOBER, 24, 10, 0, 0)
        val dateKey = "2026-10-24"
        val initialSignals = listOf(
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, base),
            RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, base + 600_000L)
        )

        // Sync #1: UsageEvents reconstructs 600s (10m)
        val recon1 = UsageSessionReconstructor.reconstruct(
            rawSignals = initialSignals,
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = base + 610_000L
        )
        val sync1 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = DailySourceSnapshot(dateKey = dateKey),
            existingEntity = null,
            eventDelta = recon1.dailyDeltas.firstOrNull(),
            observedDailyAggregateSeconds = 600,
            peakHour = 10,
            newCheckpointMillis = recon1.newCheckpointMillis,
            nowMillis = base + 610_000L
        )
        assertEquals(600, sync1.dailyEntity.instagramForegroundSeconds)
        assertEquals(1, sync1.dailyEntity.sessionsCount)
        assertFalse(sync1.usedFallbackAggregate)

        // Sync #2 and #3 with identical overlap events and same 600s daily aggregate
        val recon2 = UsageSessionReconstructor.reconstruct(
            rawSignals = initialSignals,
            checkpointMillis = recon1.newCheckpointMillis,
            initialOpenSessionStartMillis = recon1.openSessionStartMillis,
            queryEndMillis = base + 900_000L
        )
        val sync2 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = sync1.updatedSnapshot,
            existingEntity = sync1.dailyEntity,
            eventDelta = recon2.dailyDeltas.firstOrNull(),
            observedDailyAggregateSeconds = 600,
            peakHour = 10,
            newCheckpointMillis = recon2.newCheckpointMillis,
            nowMillis = base + 900_000L
        )
        val sync3 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = sync2.updatedSnapshot,
            existingEntity = sync2.dailyEntity,
            eventDelta = null,
            observedDailyAggregateSeconds = 600,
            peakHour = 10,
            newCheckpointMillis = recon2.newCheckpointMillis,
            nowMillis = base + 1_200_000L
        )

        assertEquals(600, sync2.dailyEntity.instagramForegroundSeconds)
        assertEquals(600, sync3.dailyEntity.instagramForegroundSeconds)
        assertEquals(sync1.dailyEntity.estimatedReelSeconds, sync3.dailyEntity.estimatedReelSeconds)
        assertEquals(sync1.dailyEntity.reelsEstimated, sync3.dailyEntity.reelsEstimated)
        assertEquals(1, sync3.dailyEntity.sessionsCount)
    }

    @Test
    fun `aggregate fallback after earlier usageEvents sync reconciles missing delta without stacking`() {
        val dateKey = "2026-10-24"
        val now = localTimeMillis(2026, Calendar.OCTOBER, 24, 14, 0, 0)

        // Sync #1: UsageEvents already persisted 600s (10m)
        val eventDelta = DailyTelemetryDelta(
            dateKey = dateKey,
            instagramForegroundSeconds = 600,
            estimatedReelSeconds = 390,
            reelsEstimated = 16,
            sessionsCount = 1,
            longestSessionSeconds = 600
        )
        val sync1 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = DailySourceSnapshot(dateKey = dateKey),
            existingEntity = null,
            eventDelta = eventDelta,
            observedDailyAggregateSeconds = 600,
            peakHour = 14,
            newCheckpointMillis = now,
            nowMillis = now
        )
        assertEquals(600, sync1.dailyEntity.instagramForegroundSeconds)
        assertFalse(sync1.usedFallbackAggregate)

        // Sync #2: UsageEvents returns nothing new, INTERVAL_DAILY reports 900s (only 300s missing!)
        // Must reconcile to 900s total, NEVER 600 + 900 = 1500s.
        val sync2 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = sync1.updatedSnapshot,
            existingEntity = sync1.dailyEntity,
            eventDelta = null,
            observedDailyAggregateSeconds = 900,
            peakHour = 14,
            newCheckpointMillis = now,
            nowMillis = now + 60_000L
        )
        assertEquals(900, sync2.dailyEntity.instagramForegroundSeconds)
        assertTrue(sync2.usedFallbackAggregate)
        assertEquals(EstimateSource.USAGE_STATS_AGGREGATE, sync2.updatedSnapshot.lastEstimateSource)

        // Sync #3: Repeating the same 900s fallback must remain 900s (idempotent).
        val sync3 = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = sync2.updatedSnapshot,
            existingEntity = sync2.dailyEntity,
            eventDelta = null,
            observedDailyAggregateSeconds = 900,
            peakHour = 14,
            newCheckpointMillis = now,
            nowMillis = now + 120_000L
        )
        assertEquals(900, sync3.dailyEntity.instagramForegroundSeconds)
        assertEquals(sync2.dailyEntity.reelsEstimated, sync3.dailyEntity.reelsEstimated)
    }

    @Test
    fun `partial usageEvents arriving after aggregate fallback does not double count existing daily snapshot`() {
        val dateKey = "2026-10-24"
        val now = localTimeMillis(2026, Calendar.OCTOBER, 24, 16, 0, 0)

        // Sync #1: UsageEvents empty initially -> INTERVAL_DAILY fallback captures 900s (15m)
        val fallbackFirst = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = DailySourceSnapshot(dateKey = dateKey),
            existingEntity = null,
            eventDelta = null,
            observedDailyAggregateSeconds = 900,
            peakHour = -1,
            newCheckpointMillis = 0L,
            nowMillis = now
        )
        assertEquals(900, fallbackFirst.dailyEntity.instagramForegroundSeconds)
        assertTrue(fallbackFirst.usedFallbackAggregate)

        // Sync #2: Partial UsageEvents buffer delivers a 400s session from earlier in the day
        // Total must stay 900s (NOT 900 + 400 = 1300s) since 400s is within the 900s daily snapshot.
        val partialEvents = DailyTelemetryDelta(
            dateKey = dateKey,
            instagramForegroundSeconds = 400,
            estimatedReelSeconds = 260,
            reelsEstimated = 10,
            sessionsCount = 1,
            longestSessionSeconds = 400
        )
        val afterPartialEvents = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = fallbackFirst.updatedSnapshot,
            existingEntity = fallbackFirst.dailyEntity,
            eventDelta = partialEvents,
            observedDailyAggregateSeconds = 900,
            peakHour = 16,
            newCheckpointMillis = now + 10_000L,
            nowMillis = now + 10_000L
        )
        assertEquals(900, afterPartialEvents.dailyEntity.instagramForegroundSeconds)
        assertEquals(1, afterPartialEvents.dailyEntity.sessionsCount)

        // Sync #3: Genuinely new 700s session occurs (cumulative UsageEvents = 1100s > 900s ceiling)
        val newActivityEvents = DailyTelemetryDelta(
            dateKey = dateKey,
            instagramForegroundSeconds = 700,
            estimatedReelSeconds = 455,
            reelsEstimated = 18,
            sessionsCount = 1,
            longestSessionSeconds = 700
        )
        val afterNewActivity = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = afterPartialEvents.updatedSnapshot,
            existingEntity = afterPartialEvents.dailyEntity,
            eventDelta = newActivityEvents,
            observedDailyAggregateSeconds = 1100,
            peakHour = 16,
            newCheckpointMillis = now + 800_000L,
            nowMillis = now + 800_000L
        )
        assertEquals(1100, afterNewActivity.dailyEntity.instagramForegroundSeconds)
        assertEquals(2, afterNewActivity.dailyEntity.sessionsCount)
        assertFalse(afterNewActivity.usedFallbackAggregate)
        assertEquals(EstimateSource.USAGE_EVENTS, afterNewActivity.updatedSnapshot.lastEstimateSource)
    }
}
