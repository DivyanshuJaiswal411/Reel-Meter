package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ReelTelemetryDao
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryCheckpointEntity
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.AccessibilityCoordinatorSnapshot
import com.example.data.telemetry.AccessibilitySignalCoordinator
import com.example.data.telemetry.DailySourceSnapshot
import com.example.data.telemetry.DailyTelemetryDelta
import com.example.data.telemetry.DailyTelemetryReconciler
import com.example.data.telemetry.EstimateSource
import com.example.data.telemetry.RawUsageSignal
import com.example.data.telemetry.ScrollSignalDecision
import com.example.data.telemetry.ScrollSignalSample
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.data.telemetry.UsageSessionReconstructor
import com.example.data.telemetry.UsageSignalType
import com.example.data.telemetry.UsageTelemetryManager
import com.example.data.telemetry.WindowScrollContext
import com.example.data.telemetry.WindowStateSignal
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.intervention.ReelIslandDisplaySnapshot
import com.example.ui.viewmodel.AnalyticsRange
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage7ReelDetectionTest {

    private lateinit var context: Context
    private lateinit var database: ReelMeterDatabase
    private lateinit var dao: ReelTelemetryDao

    private val igPkg = UsageTelemetryManager.INSTAGRAM_PACKAGE
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setUp() = runTest {
        context = ApplicationProvider.getApplicationContext()
        database = ReelMeterDatabase.getInstance(context)
        dao = database.telemetryDao()
        clearAllTables()
    }

    @After
    fun tearDown() = runTest {
        clearAllTables()
        context.deleteDatabase("stage7_migration_test.db")
    }

    private suspend fun clearAllTables() {
        dao.clearDaily()
        dao.clearHourly()
        dao.clearSessions()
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

    // -------------------------------------------------------------------------
    // 1. Duplicate & Rapid Scroll Filtering
    // -------------------------------------------------------------------------

    @Test
    fun duplicateScrollEvents_withinWindowOrIdenticalIndices_areSuppressedWithoutIncrement() {
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = localMillis(2026, Calendar.DECEMBER, 1, 14, 0, 0)

        coordinator.onWindowStateChanged(
            WindowStateSignal(
                timestampMillis = t0,
                className = "com.instagram.mainactivity.MainActivity",
                isFullScreen = true,
                windowId = 42
            )
        )

        // Anchor scroll
        val first = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 1_000L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 42,
                fromIndex = 0,
                toIndex = 0,
                scrollY = 0,
                scrollDeltaY = 1200
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, first.decision)
        assertEquals(0, first.assistedSignalIncrement)

        // Sub-650ms echo event from ViewPager settle animation -> suppressed as duplicate
        val subWindowEcho = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 1_350L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 42,
                fromIndex = 0,
                toIndex = 1,
                scrollY = 1200,
                scrollDeltaY = 20
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_DUPLICATE_EVENT, subWindowEcho.decision)
        assertEquals(0, subWindowEcho.assistedSignalIncrement)

        // Paced transition after 8s -> accepted
        val paced = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 9_500L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 42,
                fromIndex = 1,
                toIndex = 2,
                scrollY = 2400,
                scrollDeltaY = 1200
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, paced.decision)
        assertEquals(1, paced.assistedSignalIncrement)

        // Repeated identical signal > 4s later with identical (fromIndex, toIndex, scrollY) -> duplicate
        val identicalRepeat = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 15_000L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 42,
                fromIndex = 1,
                toIndex = 2,
                scrollY = 2400,
                scrollDeltaY = 0
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_DUPLICATE_EVENT, identicalRepeat.decision)
        assertEquals(0, identicalRepeat.assistedSignalIncrement)
        assertEquals(2, identicalRepeat.suppressedSignalsCount)
    }

    @Test
    fun rapidScrollingAndMultiIndexSkips_debounceBurstsAndCapIncrementToSingleTransition() {
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = localMillis(2026, Calendar.DECEMBER, 1, 15, 0, 0)

        // Anchor
        coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 10,
                fromIndex = 0,
                toIndex = 1,
                scrollY = 1000,
                scrollDeltaY = 1000
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )

        // Rapid burst (< 4000ms)
        val rapid1 = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 1_200L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 10,
                fromIndex = 1,
                toIndex = 2,
                scrollY = 2000,
                scrollDeltaY = 1000
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_COOLDOWN_DEBOUNCED, rapid1.decision)
        assertEquals(0, rapid1.assistedSignalIncrement)

        // Paced clean single-step ViewPager transition -> high confidence
        val singleStep = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 8_000L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 10,
                fromIndex = 2,
                toIndex = 3,
                scrollY = 3000,
                scrollDeltaY = 1000
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, singleStep.decision)
        assertEquals(1, singleStep.assistedSignalIncrement)

        // Multi-index jump (toIndex jumped 3 -> 8) only counts 1 transition (never unverified 5)
        // and yields lower geometry confidence than single-index step
        val multiJump = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 15_000L,
                className = "androidx.recyclerview.widget.RecyclerView",
                isFullScreen = true,
                windowId = 10,
                fromIndex = 3,
                toIndex = 8,
                scrollY = 6000,
                scrollDeltaY = 800
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, multiJump.decision)
        assertEquals(1, multiJump.assistedSignalIncrement)
        assertTrue(singleStep.eventConfidence > multiJump.eventConfidence)
    }

    // -------------------------------------------------------------------------
    // 2. Horizontal Carousels, Overlays / Comments / DM Contexts & Unavailable Geometry
    // -------------------------------------------------------------------------

    @Test
    fun horizontalCarouselAndOverlayContextScrolls_areSuppressedAndResetDwellAnchorOnReturn() {
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = localMillis(2026, Calendar.DECEMBER, 1, 16, 0, 0)

        coordinator.onWindowStateChanged(
            WindowStateSignal(t0, "com.instagram.mainactivity.MainActivity", isFullScreen = true, windowId = 7)
        )

        // Anchor scroll
        coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(t0 + 1_000L, "androidx.viewpager2.widget.ViewPager2", true, 7, 0, 1, 0, 1000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )

        // Horizontal Story / carousel scrub -> suppressed
        val horizontal = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 6_000L,
                className = "androidx.recyclerview.widget.RecyclerView",
                isFullScreen = true,
                windowId = 7,
                fromIndex = 0,
                toIndex = 1,
                scrollX = 600,
                scrollY = 1000,
                scrollDeltaX = 600,
                scrollDeltaY = 0
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_HORIZONTAL_SCROLL, horizontal.decision)
        assertEquals(0, horizontal.assistedSignalIncrement)

        // User opens comments / bottom sheet dialog -> context switches to NON_REEL_OVERLAY_OR_DIALOG
        val ctx = coordinator.onWindowStateChanged(
            WindowStateSignal(t0 + 7_000L, "com.instagram.comments.CommentsBottomSheetDialog", isFullScreen = false, windowId = 8)
        )
        assertEquals(WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG, ctx)

        val insideComments = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 14_000L,
                className = "androidx.recyclerview.widget.RecyclerView",
                isFullScreen = false,
                windowId = 8,
                fromIndex = 0,
                toIndex = 5,
                scrollY = 900,
                scrollDeltaY = 900
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.IGNORED_OVERLAY_CONTEXT, insideComments.decision)
        assertEquals(0, insideComments.assistedSignalIncrement)

        // User closes overlay -> returning to fullscreen must reset dwell anchor (next scroll is AWAITING_PACED_CADENCE)
        val returnedCtx = coordinator.onWindowStateChanged(
            WindowStateSignal(t0 + 18_000L, "com.instagram.mainactivity.MainActivity", isFullScreen = true, windowId = 7)
        )
        assertEquals(WindowScrollContext.FULLSCREEN_FEED_OR_REEL_CANDIDATE, returnedCtx)

        val firstAfterReturn = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 25_000L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 7,
                fromIndex = 1,
                toIndex = 2,
                scrollY = 2000,
                scrollDeltaY = 1000
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, firstAfterReturn.decision)
        assertEquals(0, firstAfterReturn.assistedSignalIncrement)
    }

    @Test
    fun missingGeometryAndBackgrounding_penalizeConfidenceAndResetSessionAnchor() {
        val coordinator = AccessibilitySignalCoordinator()
        val t0 = localMillis(2026, Calendar.DECEMBER, 1, 17, 0, 0)

        // Anchor
        coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(timestampMillis = t0, className = null, isFullScreen = true, windowId = -1),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true,
            usageAccessConfirmed = false
        )

        // Unavailable geometry (-1 indices/scroll) and unconfirmed UsageAccess -> low honest confidence
        val lowGeom = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(timestampMillis = t0 + 10_000L, className = null, isFullScreen = true, windowId = -1),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true,
            usageAccessConfirmed = false
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, lowGeom.decision)
        assertTrue(lowGeom.eventConfidence < 0.70f)

        // App backgrounded -> session end clears dwell anchor and context
        coordinator.onForegroundSessionEnded()
        assertEquals(WindowScrollContext.UNKNOWN, coordinator.currentStats().windowContext)

        // Returning to foreground later must re-establish anchor instead of counting return scroll as a Reel
        val onForegroundReturn = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(
                timestampMillis = t0 + 40_000L,
                className = "androidx.viewpager2.widget.ViewPager2",
                isFullScreen = true,
                windowId = 12,
                fromIndex = 0,
                toIndex = 1,
                scrollY = 1000,
                scrollDeltaY = 1000
            ),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true,
            usageAccessConfirmed = true
        )
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, onForegroundReturn.decision)
        assertEquals(0, onForegroundReturn.assistedSignalIncrement)
    }

    // -------------------------------------------------------------------------
    // 3. Midnight Boundary & Process-Death Snapshot Recovery
    // -------------------------------------------------------------------------

    @Test
    fun midnightBoundary_rollsOverDailyCoordinatorCountersAndSplitsUsageAcrossDaysAndHours() {
        val coordinator = AccessibilitySignalCoordinator()
        val beforeMidnight = localMillis(2026, Calendar.DECEMBER, 1, 23, 55, 0)
        val afterMidnight = localMillis(2026, Calendar.DECEMBER, 2, 0, 1, 0)

        coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(beforeMidnight, "androidx.viewpager2.widget.ViewPager2", true, 1, 0, 1, 0, 1000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        val lateNight = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(beforeMidnight + 10_000L, "androidx.viewpager2.widget.ViewPager2", true, 1, 1, 2, 0, 2000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(1, lateNight.assistedSignalIncrement)
        assertEquals(2, coordinator.currentStats().rawSignalsObserved)

        // Event after midnight rolls over daily stats cleanly for the new day
        val postMidnight = coordinator.evaluateScrollSignal(
            sample = ScrollSignalSample(afterMidnight, "androidx.viewpager2.widget.ViewPager2", true, 1, 2, 3, 0, 3000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(1, postMidnight.rawSignalsObserved)
        assertEquals(0, postMidnight.suppressedSignalsCount)

        // Verify UsageSessionReconstructor splits an active midnight-spanning session accurately
        val recon = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_FOREGROUND, beforeMidnight),
                RawUsageSignal(igPkg, "MainActivity", UsageSignalType.INSTAGRAM_BACKGROUND, localMillis(2026, Calendar.DECEMBER, 2, 0, 5, 0))
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = localMillis(2026, Calendar.DECEMBER, 2, 0, 6, 0)
        )
        assertEquals(2, recon.dailyDeltas.size)
        assertEquals("2026-12-01", recon.dailyDeltas[0].dateKey)
        assertEquals("2026-12-02", recon.dailyDeltas[1].dateKey)
        assertEquals(300, recon.dailyDeltas[0].instagramForegroundSeconds)
        assertEquals(300, recon.dailyDeltas[1].instagramForegroundSeconds)
        assertEquals(2, recon.hourlyDeltas.size)
        assertEquals(23, recon.hourlyDeltas[0].hour)
        assertEquals(0, recon.hourlyDeltas[1].hour)
    }

    @Test
    fun processDeathRecovery_restoresCoordinatorSnapshotAndPreservesCadenceOnlyForOpenLiveSession() {
        val dateKey = "2026-12-01"
        val t0 = localMillis(2026, Calendar.DECEMBER, 1, 18, 0, 0)

        val original = AccessibilitySignalCoordinator()
        original.onWindowStateChanged(WindowStateSignal(t0, "com.instagram.mainactivity.MainActivity", true, 9))
        original.evaluateScrollSignal(
            sample = ScrollSignalSample(t0 + 1_000L, "androidx.viewpager2.widget.ViewPager2", true, 9, 0, 1, 0, 1000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        original.evaluateScrollSignal(
            sample = ScrollSignalSample(t0 + 7_000L, "androidx.viewpager2.widget.ViewPager2", true, 9, 1, 2, 0, 2000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )

        val serialized = json.encodeToString(original.exportSnapshot(dateKey))
        val decoded: AccessibilityCoordinatorSnapshot = json.decodeFromString(serialized)

        // Recover within cadence window while Instagram session is open -> cadence continues immediately
        val recoveredOpen = AccessibilitySignalCoordinator()
        recoveredOpen.restoreSnapshot(
            snapshot = decoded,
            todayDateKey = dateKey,
            isSessionOpen = true,
            nowMillis = t0 + 20_000L
        )
        val afterRestart = recoveredOpen.evaluateScrollSignal(
            sample = ScrollSignalSample(t0 + 20_000L, "androidx.viewpager2.widget.ViewPager2", true, 9, 2, 3, 0, 3000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED, afterRestart.decision)
        assertEquals(1, afterRestart.assistedSignalIncrement)
        assertEquals(3, afterRestart.rawSignalsObserved)

        // Recover when previous session already closed -> preserves daily counts but resets anchor
        val recoveredClosed = AccessibilitySignalCoordinator()
        recoveredClosed.restoreSnapshot(
            snapshot = decoded,
            todayDateKey = dateKey,
            isSessionOpen = false,
            nowMillis = t0 + 20_000L
        )
        val firstNewSession = recoveredClosed.evaluateScrollSignal(
            sample = ScrollSignalSample(t0 + 25_000L, "androidx.viewpager2.widget.ViewPager2", true, 9, 2, 3, 0, 3000, scrollDeltaY = 1000),
            isTrackingPaused = false,
            isScreenInteractive = true,
            hasValidatedForegroundSession = true
        )
        assertEquals(ScrollSignalDecision.AWAITING_PACED_CADENCE, firstNewSession.decision)
        assertEquals(0, firstNewSession.assistedSignalIncrement)
    }

    // -------------------------------------------------------------------------
    // 4. Overlapping UsageEvents + Accessibility Hourly & Daily Anti-Double-Counting
    // -------------------------------------------------------------------------

    @Test
    fun overlappingUsageEventsAndAccessibility_neverDoubleCountDailyOrHourlyInRoom() = runTest {
        val dateKey = "2026-12-01"
        val tBase = localMillis(2026, Calendar.DECEMBER, 1, 20, 0, 0)

        var snapshot = DailySourceSnapshot(dateKey = dateKey)

        // 1. Live session: 3 Accessibility-assisted transitions fire in hour 20
        repeat(3) { idx ->
            val ts = tBase + (idx + 1) * 15_000L
            val existingDaily = dao.getDailyByKeyOnce(dateKey)
            val reconciled = DailyTelemetryReconciler.applyAccessibilityEstimate(
                currentSnapshot = snapshot,
                existingEntity = existingDaily,
                assistedEstimateIncrement = 1,
                currentHour = 20,
                nowMillis = ts,
                meanSignalConfidence = 0.85f,
                suppressedScrollEvents = 1
            )
            snapshot = reconciled.updatedSnapshot
            dao.upsertDaily(reconciled.dailyEntity)

            val existingHour = dao.getHourlyRowOnce(dateKey, 20)
            dao.upsertHourly(
                HourlyUsageEntity(
                    dateKey = dateKey,
                    hour = 20,
                    instagramForegroundSeconds = existingHour?.instagramForegroundSeconds ?: 0,
                    estimatedReelSeconds = existingHour?.estimatedReelSeconds ?: 0,
                    reelsDetected = existingHour?.reelsDetected ?: 0,
                    reelsEstimated = (existingHour?.reelsEstimated ?: 0) + 1,
                    updatedAtMillis = ts,
                    syncState = SyncStatus.PENDING_UPLOAD.name
                )
            )
        }

        assertEquals(3, snapshot.pendingSessionAccessibilityReels)
        assertEquals(3, snapshot.pendingHourlyAccessibilityReels[20])
        assertEquals(3, dao.getHourlyRowOnce(dateKey, 20)?.reelsEstimated)

        // 2. Now the UsageEvents session closes with 120s (which estimates ~5 Reels in hour 20).
        // Daily AND hourly reconciliation must absorb pending (3) into UsageEvents (5) -> total 5, NEVER 5 + 3 = 8!
        val eventDailyDelta = DailyTelemetryDelta(
            dateKey = dateKey,
            instagramForegroundSeconds = 120,
            estimatedReelSeconds = 78,
            reelsEstimated = 5,
            sessionsCount = 1,
            longestSessionSeconds = 120
        )
        val usageHourDeltaReels = 5
        val existingHour = dao.getHourlyRowOnce(dateKey, 20)
        val pendingAccForHour = snapshot.pendingHourlyAccessibilityReels[20] ?: 0
        val priorNonPendingReels = ((existingHour?.reelsEstimated ?: 0) - pendingAccForHour).coerceAtLeast(0)
        val mergedHourReels = priorNonPendingReels + maxOf(usageHourDeltaReels, pendingAccForHour)

        dao.upsertHourly(
            HourlyUsageEntity(
                dateKey = dateKey,
                hour = 20,
                instagramForegroundSeconds = (existingHour?.instagramForegroundSeconds ?: 0) + 120,
                estimatedReelSeconds = (existingHour?.estimatedReelSeconds ?: 0) + 78,
                reelsDetected = 0,
                reelsEstimated = mergedHourReels,
                updatedAtMillis = tBase + 120_000L,
                syncState = SyncStatus.PENDING_UPLOAD.name
            )
        )

        val finalReconciled = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = snapshot,
            existingEntity = dao.getDailyByKeyOnce(dateKey),
            eventDelta = eventDailyDelta,
            observedDailyAggregateSeconds = 120,
            peakHour = 20,
            newCheckpointMillis = tBase + 120_000L,
            nowMillis = tBase + 120_000L
        )
        dao.upsertDaily(finalReconciled.dailyEntity)

        val savedDaily = dao.getDailyByKeyOnce(dateKey)!!
        val savedHourly = dao.getHourlyRowOnce(dateKey, 20)!!

        // Anti-double-counting assertions
        assertEquals(5, savedDaily.reelsEstimated)
        assertEquals(5, savedHourly.reelsEstimated)
        assertEquals(0, savedDaily.reelsDetected)
        assertEquals(0, savedHourly.reelsDetected)
        assertEquals(3, savedDaily.accessibilityEstimatedReels)
        assertTrue(finalReconciled.updatedSnapshot.pendingHourlyAccessibilityReels.isEmpty())
        assertEquals(0, finalReconciled.updatedSnapshot.pendingSessionAccessibilityReels)
        assertTrue(savedDaily.detectionConfidencePercent in 55..90)
    }

    // -------------------------------------------------------------------------
    // 5. Room MIGRATION_2_3 Schema Upgrade & Historical Integrity
    // -------------------------------------------------------------------------

    @Test
    fun roomMigration2To3_preservesExistingV2DataWithoutPromotingEstimatesToDetected() = runTest {
        val dbName = "stage7_migration_test.db"
        context.deleteDatabase(dbName)

        // Create authentic v2 SQLite database and insert existing rows
        val v2Config = SupportSQLiteOpenHelper.Configuration.builder(context)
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
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(v2Config)
        v2Helper.writableDatabase.use { sqlDb ->
            sqlDb.execSQL(
                """
                INSERT INTO daily_telemetry (
                    dateKey, dayEpochMillis, dateLabel, shortDay, fullDayName,
                    instagramForegroundSeconds, estimatedReelSeconds, reelsDetected, reelsEstimated,
                    accuracyTier, sessionsCount, longestSessionSeconds, peakHour, peakTimeLabel,
                    lastProcessedEventMillis, syncState, lastSyncedAtMillis, updatedAtMillis
                ) VALUES (
                    '2026-11-30', 1764460800000, 'Nov 30', 'M', 'Mon',
                    1800, 1170, 0, 45,
                    'USAGE_ESTIMATE', 4, 720, 21, '9:00 PM',
                    1764500000000, 'SYNCED', 1764501000000, 1764500500000
                )
                """.trimIndent()
            )
            sqlDb.execSQL(
                """
                INSERT INTO telemetry_checkpoint (id, lastProcessedUsageEventMillis, lastCloudSyncMillis, lastSyncStatus, lastSyncError)
                VALUES ('primary', 1764500000000, 1764501000000, 'SYNCED', NULL)
                """.trimIndent()
            )
        }
        v2Helper.close()

        // Open through Room using MIGRATION_2_3 (validates full v3 schema match)
        val migratedDb = Room.databaseBuilder(context, ReelMeterDatabase::class.java, dbName)
            .addMigrations(ReelMeterDatabase.MIGRATION_1_2, ReelMeterDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        try {
            val migratedDao = migratedDb.telemetryDao()
            val row: DailyTelemetryEntity? = migratedDao.getDailyByKeyOnce("2026-11-30")
            val cp: TelemetryCheckpointEntity? = migratedDao.getCheckpointOnce()

            assertNotNull(row)
            assertEquals(1800, row!!.instagramForegroundSeconds)
            assertEquals(1170, row.estimatedReelSeconds)
            assertEquals(0, row.reelsDetected) // Must NEVER convert historical estimates to detected
            assertEquals(45, row.reelsEstimated)
            assertEquals(0, row.accessibilityEstimatedReels)
            assertEquals(0, row.detectionConfidencePercent)
            assertEquals(0, row.suppressedScrollEvents)
            assertEquals(SyncStatus.SYNCED.name, row.syncState)
            assertNotNull(cp)
            assertEquals(1764500000000L, cp!!.lastProcessedUsageEventMillis)
        } finally {
            migratedDb.close()
        }
    }

    // -------------------------------------------------------------------------
    // 6. Confidence Scoring Formula & UI / Analytics Honesty Checks
    // -------------------------------------------------------------------------

    @Test
    fun confidenceFormulaAndUiLabels_capAutomatedSignalsBelow100AndReportHonestBounds() {
        val unavailable = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = false,
            usedFallbackAggregate = false,
            accessibilitySignalsCount = 0,
            meanSignalConfidence = 0f,
            hasManualCheckIn = false,
            hasAnyTelemetry = false
        )
        assertEquals(0, unavailable)

        val fallbackOnly = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = false,
            usedFallbackAggregate = true,
            accessibilitySignalsCount = 0,
            meanSignalConfidence = 0f,
            hasManualCheckIn = false,
            hasAnyTelemetry = true
        )
        assertEquals(35, fallbackOnly)

        val usageOnly = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = true,
            usedFallbackAggregate = false,
            accessibilitySignalsCount = 0,
            meanSignalConfidence = 0f,
            hasManualCheckIn = false,
            hasAnyTelemetry = true
        )
        assertEquals(55, usageOnly)

        val assistedPerfectSignal = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = true,
            usedFallbackAggregate = false,
            accessibilitySignalsCount = 12,
            meanSignalConfidence = 1.0f,
            hasManualCheckIn = false,
            hasAnyTelemetry = true
        )
        assertEquals(90, assistedPerfectSignal) // Hard-capped below 100% because no 1:1 Reel API exists

        val accessibilityOnly = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = false,
            usedFallbackAggregate = false,
            accessibilitySignalsCount = 5,
            meanSignalConfidence = 0.65f,
            hasManualCheckIn = false,
            hasAnyTelemetry = true
        )
        assertTrue(accessibilityOnly in 15..45)

        val manualOnly = DailyTelemetryReconciler.computeDailyConfidencePercent(
            hasUsageEvents = false,
            usedFallbackAggregate = false,
            accessibilitySignalsCount = 0,
            meanSignalConfidence = 0f,
            hasManualCheckIn = true,
            hasAnyTelemetry = true
        )
        assertEquals(100, manualOnly)

        // Verify UI Display Snapshot and AnalyticsSummary honor confidence and estimated labels
        val daily = DailyTelemetryEntity(
            dateKey = "2026-12-01",
            dayEpochMillis = TelemetryDateUtils.dayStartMillis("2026-12-01"),
            dateLabel = "Dec 1",
            shortDay = "T",
            fullDayName = "Tue",
            instagramForegroundSeconds = 1200,
            estimatedReelSeconds = 780,
            reelsDetected = 0,
            reelsEstimated = 30,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            accessibilityEstimatedReels = 12,
            detectionConfidencePercent = 82,
            suppressedScrollEvents = 9
        )
        val engine = TrackingEngineState(
            trackingStatus = TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE,
            isInstagramInstalled = true,
            usageAccessGranted = true,
            overlayGranted = true,
            accessibilityEnabled = true,
            isInstagramInForeground = true,
            dailyConfidencePercent = 82,
            dailyEstimateSource = EstimateSource.USAGE_EVENTS_WITH_ACCESSIBILITY
        )
        val islandSnapshot = ReelIslandDisplaySnapshot.from(daily, UserPreferences(), engine)
        assertTrue(islandSnapshot.isEstimated)
        assertEquals(82, islandSnapshot.detectionConfidencePercent)
        assertEquals(0, islandSnapshot.reelsDetected)

        val summary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.TODAY,
            dailyRows = listOf(daily),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = engine,
            nowMillis = TelemetryDateUtils.dayStartMillis("2026-12-01") + 12 * 3_600_000L
        )
        assertEquals(82, summary.averageConfidencePercent)
        assertEquals(0, summary.verifiedReelsDetected)
        assertEquals(30, summary.reelsEstimated)
    }
}
