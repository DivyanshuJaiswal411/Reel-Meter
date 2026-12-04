package com.example

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.EstimateSource
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.domain.intervention.InterventionPersistenceState
import com.example.domain.intervention.InterventionSeverity
import com.example.domain.intervention.InterventionTriggerReason
import com.example.domain.intervention.MindfulInterventionEngine
import com.example.domain.intervention.OverlayHiddenReason
import com.example.domain.intervention.OverlayLayoutRenderKey
import com.example.domain.intervention.OverlayVisibilityInput
import com.example.domain.intervention.ReelIslandDisplaySnapshot
import com.example.domain.intervention.ReelIslandVisibilityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage5ReelIslandInterventionTest {

    private fun eligibleInput(
        reelIslandEnabled: Boolean = true,
        overlayPermissionGranted: Boolean = true,
        usageAccessGranted: Boolean = true,
        isInstagramInstalled: Boolean = true,
        isTrackingPaused: Boolean = false,
        isInstagramInForeground: Boolean = true,
        isScreenInteractive: Boolean = true,
        isKeyguardLocked: Boolean = false
    ) = OverlayVisibilityInput(
        reelIslandEnabled = reelIslandEnabled,
        overlayPermissionGranted = overlayPermissionGranted,
        usageAccessGranted = usageAccessGranted,
        isInstagramInstalled = isInstagramInstalled,
        isTrackingPaused = isTrackingPaused,
        isInstagramInForeground = isInstagramInForeground,
        isScreenInteractive = isScreenInteractive,
        isKeyguardLocked = isKeyguardLocked
    )

    private fun sampleDaily(
        fgSeconds: Int = 1800,
        estReelSeconds: Int = 1170,
        reelsDetected: Int = 0,
        reelsEstimated: Int = 47,
        accuracyTier: TelemetryAccuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE
    ) = DailyTelemetryEntity(
        dateKey = "2026-12-01",
        dayEpochMillis = 1764547200000L,
        dateLabel = "Dec 1",
        shortDay = "T",
        fullDayName = "Tue",
        instagramForegroundSeconds = fgSeconds,
        estimatedReelSeconds = estReelSeconds,
        reelsDetected = reelsDetected,
        reelsEstimated = reelsEstimated,
        accuracyTier = accuracyTier.name,
        sessionsCount = 3,
        longestSessionSeconds = 900,
        peakHour = 21,
        peakTimeLabel = "9 PM"
    )

    private fun activeEngineState(
        sessionStartMillis: Long = 1_000_000L,
        trackingStatus: TrackingStatus = TrackingStatus.USAGE_BASED,
        accessibilityEnabled: Boolean = false
    ) = TrackingEngineState(
        trackingStatus = trackingStatus,
        isInstagramInstalled = true,
        usageAccessGranted = true,
        overlayGranted = true,
        accessibilityEnabled = accessibilityEnabled,
        isTrackingPaused = false,
        isInstagramInForeground = true,
        activeSessionStartMillis = sessionStartMillis
    )

    // -------------------------------------------------------------------------
    // 1. Visibility & Lifecycle Policy Tests
    // -------------------------------------------------------------------------

    @Test
    fun visibility_instagramForegroundUnlockedAndEligible_showsOverlay() {
        val decision = ReelIslandVisibilityPolicy.evaluate(eligibleInput())
        assertTrue(decision.shouldShowOverlay)
        assertTrue(decision.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.VISIBLE, decision.hiddenReason)
    }

    @Test
    fun visibility_instagramBackgrounded_hidesOverlayImmediately() {
        val decision = ReelIslandVisibilityPolicy.evaluate(
            eligibleInput(isInstagramInForeground = false)
        )
        assertFalse(decision.shouldShowOverlay)
        assertTrue(decision.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.INSTAGRAM_NOT_FOREGROUND, decision.hiddenReason)
    }

    @Test
    fun visibility_screenOffOrKeyguardLocked_hidesOverlayAndRestoresOnUnlock() {
        val screenOff = ReelIslandVisibilityPolicy.evaluate(
            eligibleInput(isScreenInteractive = false)
        )
        assertFalse(screenOff.shouldShowOverlay)
        assertEquals(OverlayHiddenReason.SCREEN_OFF, screenOff.hiddenReason)

        val locked = ReelIslandVisibilityPolicy.evaluate(
            eligibleInput(isScreenInteractive = true, isKeyguardLocked = true)
        )
        assertFalse(locked.shouldShowOverlay)
        assertEquals(OverlayHiddenReason.KEYGUARD_LOCKED, locked.hiddenReason)

        val unlocked = ReelIslandVisibilityPolicy.evaluate(
            eligibleInput(isScreenInteractive = true, isKeyguardLocked = false, isInstagramInForeground = true)
        )
        assertTrue(unlocked.shouldShowOverlay)
        assertEquals(OverlayHiddenReason.VISIBLE, unlocked.hiddenReason)
    }

    @Test
    fun visibility_trackingPausedOrPermissionsRevoked_stopsServiceAndHidesOverlay() {
        val paused = ReelIslandVisibilityPolicy.evaluate(eligibleInput(isTrackingPaused = true))
        assertFalse(paused.shouldShowOverlay)
        assertFalse(paused.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.TRACKING_PAUSED, paused.hiddenReason)

        val noOverlay = ReelIslandVisibilityPolicy.evaluate(eligibleInput(overlayPermissionGranted = false))
        assertFalse(noOverlay.shouldShowOverlay)
        assertFalse(noOverlay.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.OVERLAY_PERMISSION_REVOKED, noOverlay.hiddenReason)

        val noUsage = ReelIslandVisibilityPolicy.evaluate(eligibleInput(usageAccessGranted = false))
        assertFalse(noUsage.shouldShowOverlay)
        assertFalse(noUsage.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.USAGE_ACCESS_REVOKED, noUsage.hiddenReason)

        val disabled = ReelIslandVisibilityPolicy.evaluate(eligibleInput(reelIslandEnabled = false))
        assertFalse(disabled.shouldShowOverlay)
        assertFalse(disabled.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.ISLAND_DISABLED, disabled.hiddenReason)

        val notInstalled = ReelIslandVisibilityPolicy.evaluate(eligibleInput(isInstagramInstalled = false))
        assertFalse(notInstalled.shouldShowOverlay)
        assertFalse(notInstalled.shouldKeepServiceRunning)
        assertEquals(OverlayHiddenReason.INSTAGRAM_NOT_INSTALLED, notInstalled.hiddenReason)
    }

    @Test
    fun renderKey_deduplicatesIdenticalLayoutConfiguration() {
        val k1 = OverlayLayoutRenderKey(
            alignment = IslandAlignment.CENTER,
            opacity = 0.85f,
            scale = IslandScale.COMPACT,
            tierIndex = 1,
            isExpanded = false,
            showInterventionCard = false
        )
        val k2 = OverlayLayoutRenderKey(
            alignment = IslandAlignment.CENTER,
            opacity = 0.85f,
            scale = IslandScale.COMPACT,
            tierIndex = 1,
            isExpanded = false,
            showInterventionCard = false
        )
        val k3 = k1.copy(isExpanded = true)
        assertEquals(k1, k2)
        assertNotEquals(k1, k3)
    }

    // -------------------------------------------------------------------------
    // 2. MindfulInterventionEngine Tests
    // -------------------------------------------------------------------------

    @Test
    fun intervention_zeroUsageOrMissingTelemetry_neverTriggersPrompt() {
        val prefs = UserPreferences(
            reelIslandEnabled = true,
            softFrictionEnabled = true,
            sleepGuardEnabled = true,
            sleepGuardStartHour = 21,
            sleepGuardEndHour = 7
        )

        val zeroEval = MindfulInterventionEngine.evaluate(
            today = null,
            prefs = prefs,
            engineState = activeEngineState(),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 22
        )
        assertFalse(zeroEval.shouldShowPrompt)
        assertEquals(InterventionSeverity.NONE, zeroEval.severity)

        val missingPermEval = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 120),
            prefs = prefs,
            engineState = activeEngineState().copy(usageAccessGranted = false),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 22
        )
        assertFalse(missingPermEval.shouldShowPrompt)

        val pausedEval = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 120),
            prefs = prefs,
            engineState = activeEngineState().copy(isTrackingPaused = true),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 22
        )
        assertFalse(pausedEval.shouldShowPrompt)
    }

    @Test
    fun intervention_thresholdTiersTriggerCorrectSeverities() {
        val prefs = UserPreferences(
            emojiThresholds = EmojiThresholds(lowMax = 30, moderateMax = 75, highMax = 150),
            dailyReelQuota = 200,
            dailyMinuteQuota = 180
        )

        val tier0 = MindfulInterventionEngine.evaluate(
            today = sampleDaily(fgSeconds = 300, estReelSeconds = 195, reelsEstimated = 20),
            prefs = prefs,
            engineState = activeEngineState(),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 14
        )
        assertFalse(tier0.shouldShowPrompt)

        val tier1 = MindfulInterventionEngine.evaluate(
            today = sampleDaily(fgSeconds = 1500, estReelSeconds = 975, reelsEstimated = 45),
            prefs = prefs,
            engineState = activeEngineState(),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 14
        )
        assertTrue(tier1.shouldShowPrompt)
        assertEquals(1, tier1.tierIndex)
        assertEquals(InterventionSeverity.GENTLE_AWARENESS, tier1.severity)
        assertEquals(InterventionTriggerReason.THRESHOLD_MODERATE, tier1.triggerReason)

        val tier2 = MindfulInterventionEngine.evaluate(
            today = sampleDaily(fgSeconds = 3000, estReelSeconds = 1950, reelsEstimated = 110),
            prefs = prefs,
            engineState = activeEngineState(),
            persistence = InterventionPersistenceState(),
            currentHourOfDay = 14
        )
        assertTrue(tier2.shouldShowPrompt)
        assertEquals(2, tier2.tierIndex)
        assertEquals(InterventionSeverity.PAUSE_AND_REFLECT, tier2.severity)
        assertEquals(InterventionTriggerReason.THRESHOLD_HIGH, tier2.triggerReason)
    }

    @Test
    fun intervention_dismissalSuppressesSameTierWithinSession_retriggersOnHigherTierCooldownOrNewSession() {
        val prefs = UserPreferences(
            emojiThresholds = EmojiThresholds(lowMax = 30, moderateMax = 75, highMax = 150),
            dailyReelQuota = 250,
            dailyMinuteQuota = 240
        )
        val cooldownMs = 15 * 60_000L
        val session1Start = 10_000_000L
        val dismissedAt = 10_300_000L

        val persistence = InterventionPersistenceState(
            lastDismissedAtMillis = dismissedAt,
            dismissedSessionStartMillis = session1Start,
            dismissedTierIndex = 1
        )

        // Same session, same tier, inside cooldown -> suppressed
        val suppressed = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 50),
            prefs = prefs,
            engineState = activeEngineState(sessionStartMillis = session1Start),
            persistence = persistence,
            nowMillis = dismissedAt + 60_000L,
            currentHourOfDay = 14,
            cooldownMillis = cooldownMs
        )
        assertFalse(suppressed.shouldShowPrompt)
        assertTrue(suppressed.cooldownRemainingMillis > 0L)

        // Higher tier crossed in same session -> re-triggers
        val escalated = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 95),
            prefs = prefs,
            engineState = activeEngineState(sessionStartMillis = session1Start),
            persistence = persistence,
            nowMillis = dismissedAt + 60_000L,
            currentHourOfDay = 14,
            cooldownMillis = cooldownMs
        )
        assertTrue(escalated.shouldShowPrompt)
        assertEquals(2, escalated.tierIndex)

        // Cooldown expired in same session -> re-triggers
        val afterCooldown = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 50),
            prefs = prefs,
            engineState = activeEngineState(sessionStartMillis = session1Start),
            persistence = persistence,
            nowMillis = dismissedAt + cooldownMs + 1_000L,
            currentHourOfDay = 14,
            cooldownMillis = cooldownMs
        )
        assertTrue(afterCooldown.shouldShowPrompt)

        // New Instagram session -> re-triggers cleanly even before cooldown elapsed
        val newSession = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 50),
            prefs = prefs,
            engineState = activeEngineState(sessionStartMillis = session1Start + 120_000L),
            persistence = persistence,
            nowMillis = dismissedAt + 120_000L,
            currentHourOfDay = 14,
            cooldownMillis = cooldownMs
        )
        assertTrue(newSession.shouldShowPrompt)
    }

    @Test
    fun intervention_continueIntentionallyEnforcesCooldownAndSleepGuardRespectsWrapAround() {
        val prefs = UserPreferences(
            emojiThresholds = EmojiThresholds(lowMax = 30, moderateMax = 75, highMax = 150),
            sleepGuardEnabled = true,
            sleepGuardStartHour = 22,
            sleepGuardEndHour = 7
        )
        val now = 20_000_000L
        val persistence = InterventionPersistenceState(
            continueUntilMillis = now + 900_000L,
            lastAcknowledgedTierIndex = 2,
            acknowledgedSessionStartMillis = 19_000_000L
        )

        val duringContinue = MindfulInterventionEngine.evaluate(
            today = sampleDaily(reelsEstimated = 100),
            prefs = prefs,
            engineState = activeEngineState(sessionStartMillis = 19_000_000L),
            persistence = persistence,
            nowMillis = now + 120_000L,
            currentHourOfDay = 15
        )
        assertFalse(duringContinue.shouldShowPrompt)
        assertEquals("Intentional continue cooldown active", duringContinue.suppressionReason)

        // Sleep Guard triggers during night hours (23:00 and 02:00), inactive at 14:00
        assertTrue(MindfulInterventionEngine.isHourInSleepWindow(23, 22, 7))
        assertTrue(MindfulInterventionEngine.isHourInSleepWindow(2, 22, 7))
        assertFalse(MindfulInterventionEngine.isHourInSleepWindow(14, 22, 7))

        val sleepPrompt = MindfulInterventionEngine.evaluate(
            today = sampleDaily(fgSeconds = 600, estReelSeconds = 390, reelsEstimated = 15),
            prefs = prefs,
            engineState = activeEngineState(),
            persistence = InterventionPersistenceState(),
            nowMillis = now,
            currentHourOfDay = 23
        )
        assertTrue(sleepPrompt.shouldShowPrompt)
        assertEquals(InterventionTriggerReason.SLEEP_GUARD_WINDOW, sleepPrompt.triggerReason)
        assertEquals(InterventionSeverity.MINDFUL_CHECK_IN, sleepPrompt.severity)
    }

    // -------------------------------------------------------------------------
    // 3. Telemetry Display Separation & Accuracy Integrity Tests
    // -------------------------------------------------------------------------

    @Test
    fun displaySnapshot_separatesForegroundAndReelTime_andNeverPromotesEstimatesToVerified() {
        val prefs = UserPreferences()
        val daily = sampleDaily(
            fgSeconds = 3600,        // 60m Instagram foreground
            estReelSeconds = 2340,   // 39m estimated Reel time
            reelsDetected = 0,       // Strict: Accessibility never increments reelsDetected
            reelsEstimated = 94,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED
        )
        val engine = activeEngineState(
            trackingStatus = TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE,
            accessibilityEnabled = true
        ).copy(accessibilityEstimatedReelsToday = 14, dailyEstimateSource = EstimateSource.USAGE_EVENTS_WITH_ACCESSIBILITY)

        val snapshot = ReelIslandDisplaySnapshot.from(daily, prefs, engine)

        assertEquals(60, snapshot.todayInstagramForegroundMinutes)
        assertEquals(39, snapshot.todayEstimatedReelMinutes)
        assertEquals("1h 0m", snapshot.foregroundTimeLabel)
        assertEquals("39m", snapshot.estimatedReelTimeLabel)
        assertEquals(0, snapshot.reelsDetected)
        assertEquals(94, snapshot.reelsEstimated)
        assertEquals("~94 estimated Reels", snapshot.countBreakdownLabel)
        assertEquals("Est. (Usage + Signal)", snapshot.accuracyLabel)
        assertTrue(snapshot.isEstimated)
        assertEquals("~94", snapshot.compactPillText)
    }

    @Test
    fun displaySnapshot_zeroTelemetryAndTrackingStates_neverProduceFakeValues() {
        val prefs = UserPreferences()
        val pausedSnapshot = ReelIslandDisplaySnapshot.from(
            today = null,
            prefs = prefs,
            engineState = TrackingEngineState(
                trackingStatus = TrackingStatus.TRACKING_PAUSED,
                isTrackingPaused = true
            )
        )
        assertFalse(pausedSnapshot.hasTelemetry)
        assertEquals(0, pausedSnapshot.todayInstagramForegroundMinutes)
        assertEquals(0, pausedSnapshot.todayEstimatedReelMinutes)
        assertEquals(0, pausedSnapshot.effectiveReelsCount)
        assertEquals("0m", pausedSnapshot.foregroundTimeLabel)
        assertEquals("0m", pausedSnapshot.estimatedReelTimeLabel)
        assertEquals("Paused", pausedSnapshot.compactPillText)
        assertEquals("No Reels activity logged today", pausedSnapshot.countBreakdownLabel)

        val missingPermSnapshot = ReelIslandDisplaySnapshot.from(
            today = null,
            prefs = prefs,
            engineState = TrackingEngineState(trackingStatus = TrackingStatus.PERMISSION_UNAVAILABLE)
        )
        assertEquals("Grant", missingPermSnapshot.compactPillText)
    }
}
