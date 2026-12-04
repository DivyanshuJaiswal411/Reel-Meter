package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ReelTelemetryDao
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.notifications.NotificationPolicyEngine
import com.example.data.notifications.NotificationScheduler
import com.example.data.notifications.NotificationThresholdKey
import com.example.data.notifications.ReelMeterNotificationChannels
import com.example.data.notifications.ReelMeterNotificationManager
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.NotificationLedgerState
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.telemetry.DailySourceSnapshot
import com.example.data.telemetry.DailyTelemetryReconciler
import com.example.data.telemetry.EstimateSource
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.RawUsageSignal
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.data.telemetry.UsageSessionReconstructor
import com.example.data.telemetry.UsageSignalType
import com.example.data.telemetry.UsageTelemetryManager
import com.example.domain.intervention.InterventionPersistenceState
import com.example.service.NotificationActionReceiver
import com.example.ui.navigation.NotificationRouteMapper
import com.example.ui.navigation.ReelMeterRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage8NotificationTest {

    private lateinit var context: Context
    private lateinit var database: ReelMeterDatabase
    private lateinit var dao: ReelTelemetryDao
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() = runTest {
        context = ApplicationProvider.getApplicationContext()
        database = ReelMeterDatabase.getInstance(context)
        dao = database.telemetryDao()
        prefsRepo = UserPreferencesRepository(context)
        notificationManager = context.getSystemService(NotificationManager::class.java)

        clearAllTables()
        prefsRepo.resetAll()
        notificationManager.cancelAll()
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ensureWorkManagerInitialized()
    }

    @After
    fun tearDown() = runTest {
        WorkManager.getInstance(context).cancelAllWork()
        notificationManager.cancelAll()
        clearAllTables()
        prefsRepo.resetAll()
    }

    private fun ensureWorkManagerInitialized() {
        runCatching { WorkManager.getInstance(context) }.getOrElse {
            WorkManager.initialize(
                context,
                Configuration.Builder().build()
            )
        }
    }

    private suspend fun clearAllTables() {
        dao.clearDaily()
        dao.clearSessions()
        dao.clearHourly()
        dao.clearCheckpoint()
    }

    private fun millisInZone(
        timeZone: TimeZone,
        year: Int,
        monthZeroBased: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long {
        return Calendar.getInstance(timeZone).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun sampleDaily(
        dateKey: String,
        fgSeconds: Int = 1800,
        estReelSeconds: Int = 1200,
        reelsDetected: Int = 0,
        reelsEstimated: Int = 45,
        accuracyTier: TelemetryAccuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE
    ) = DailyTelemetryEntity(
        dateKey = dateKey,
        dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
        dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
        shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
        fullDayName = TelemetryDateUtils.fullDayName(dateKey),
        instagramForegroundSeconds = fgSeconds,
        estimatedReelSeconds = estReelSeconds,
        reelsDetected = reelsDetected,
        reelsEstimated = reelsEstimated,
        accuracyTier = accuracyTier.name,
        sessionsCount = 2,
        longestSessionSeconds = fgSeconds / 2,
        peakHour = 14,
        peakTimeLabel = "2:00 PM",
        syncState = SyncStatus.PENDING_UPLOAD.name,
        updatedAtMillis = System.currentTimeMillis()
    )

    // -------------------------------------------------------------------------
    // 1. Notification Channel Creation
    // -------------------------------------------------------------------------

    @Test
    fun ensureNotificationChannels_registersThreeDistinctChannelsWithExpectedImportances() {
        ReelMeterNotificationManager.ensureNotificationChannels(context)

        val channels = notificationManager.notificationChannels.associateBy { it.id }
        val daily = channels[ReelMeterNotificationChannels.CHANNEL_DAILY_ALERTS]
        val quota = channels[ReelMeterNotificationChannels.CHANNEL_QUOTA_REACHED]
        val mindful = channels[ReelMeterNotificationChannels.CHANNEL_MINDFUL_REMINDERS]

        assertNotNull(daily)
        assertNotNull(quota)
        assertNotNull(mindful)

        assertEquals("Daily Usage Alerts", daily?.name?.toString())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, daily?.importance)

        assertEquals("Quota Reached", quota?.name?.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, quota?.importance)

        assertEquals("Mindful Reminders", mindful?.name?.toString())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, mindful?.importance)
    }

    // -------------------------------------------------------------------------
    // 2. Permission Granted vs Denied + Tracking Continuity
    // -------------------------------------------------------------------------

    @Test
    fun deniedNotificationPermission_suppressesPostingWhileTrackingContinuesNormally() = runTest {
        val zone = TimeZone.getTimeZone("UTC")
        val t0 = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 15, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(t0, zone)

        // Revoke POST_NOTIFICATIONS on Android 13+ (SDK 34)
        Shadows.shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(PermissionStatusHelper.hasNotificationPermission(context))

        // Quota-exceeding telemetry exists in Room
        dao.upsertDaily(
            sampleDaily(
                dateKey = dateKey,
                fgSeconds = 7500,
                estReelSeconds = 5400,
                reelsEstimated = 160
            )
        )

        val decisionDenied = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = t0, timeZone = zone)
        assertTrue(decisionDenied.notificationsToPost.isEmpty())
        assertTrue(decisionDenied.suppressionReasons.any { it.contains("permission", ignoreCase = true) })
        assertEquals(0, Shadows.shadowOf(notificationManager).allNotifications.size)

        // Verify Room tracking & UsageSessionReconstructor still operate normally without notification permission
        val reconstruction = UsageSessionReconstructor.reconstruct(
            rawSignals = listOf(
                RawUsageSignal(UsageTelemetryManager.INSTAGRAM_PACKAGE, signalType = UsageSignalType.INSTAGRAM_FOREGROUND, timestampMillis = t0 + 1_000L),
                RawUsageSignal(UsageTelemetryManager.INSTAGRAM_PACKAGE, signalType = UsageSignalType.INSTAGRAM_BACKGROUND, timestampMillis = t0 + 301_000L)
            ),
            checkpointMillis = 0L,
            initialOpenSessionStartMillis = 0L,
            queryEndMillis = t0 + 302_000L
        )
        val merged = DailyTelemetryReconciler.reconcileUsageAndFallback(
            currentSnapshot = DailySourceSnapshot(
                dateKey = dateKey,
                eventForegroundSeconds = 7500,
                eventEstimatedReelSeconds = 5400,
                eventReelsEstimated = 160
            ),
            existingEntity = dao.getDailyByKeyOnce(dateKey),
            eventDelta = reconstruction.dailyDeltas.first(),
            observedDailyAggregateSeconds = null,
            peakHour = 15,
            newCheckpointMillis = reconstruction.newCheckpointMillis,
            nowMillis = t0 + 302_000L
        )
        dao.upsertDaily(merged.dailyEntity)
        assertEquals(7800, dao.getDailyByKeyOnce(dateKey)?.instagramForegroundSeconds)

        // Now grant POST_NOTIFICATIONS and verify alert fires cleanly
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(PermissionStatusHelper.hasNotificationPermission(context))

        val decisionGranted = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = t0 + 400_000L, timeZone = zone)
        assertEquals(1, decisionGranted.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_100_REELS, decisionGranted.notificationsToPost.first().thresholdKey)
        assertEquals(1, Shadows.shadowOf(notificationManager).allNotifications.size)
    }

    @Test
    fun notificationsDisabled_mutesPostingWithoutStoppingLocalTracking() = runTest {
        val zone = TimeZone.getTimeZone("UTC")
        val now = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 16, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(now, zone)

        prefsRepo.setNotificationsEnabled(false)
        dao.upsertDaily(sampleDaily(dateKey = dateKey, fgSeconds = 8000, reelsEstimated = 180))

        val decision = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = now, timeZone = zone)
        assertTrue(decision.notificationsToPost.isEmpty())
        assertEquals(0, Shadows.shadowOf(notificationManager).allNotifications.size)
        assertTrue(dao.getDailyByKeyOnce(dateKey)?.instagramForegroundSeconds == 8000)
    }

    // -------------------------------------------------------------------------
    // 3. Daily Thresholds & Deduplication
    // -------------------------------------------------------------------------

    @Test
    fun thresholdDetection_andDuplicateSuppression_firesOncePerTierPerDay() {
        val zone = TimeZone.getTimeZone("UTC")
        val t1 = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 12, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(t1, zone)
        val prefs = UserPreferences(
            dailyReelQuota = 100,
            dailyMinuteQuota = 100,
            emojiThresholds = EmojiThresholds(lowMax = 20, moderateMax = 50, highMax = 90),
            mindfulRemindersEnabled = false
        )

        // Elevated pace (crossed moderateMax=50 -> tier 2, < 80%)
        val elevated = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 1800, reelsEstimated = 60),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = t1,
            timeZone = zone
        )
        assertEquals(1, elevated.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.THRESHOLD_ELEVATED, elevated.notificationsToPost.first().thresholdKey)
        assertEquals(ReelMeterNotificationChannels.CHANNEL_DAILY_ALERTS, elevated.notificationsToPost.first().channelId)

        // Same usage later that day must NOT trigger duplicate alert
        val duplicateElevated = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 1900, reelsEstimated = 65),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = elevated.updatedLedger,
            permissionGranted = true,
            nowMillis = t1 + 600_000L,
            timeZone = zone
        )
        assertTrue(duplicateElevated.notificationsToPost.isEmpty())

        // Crossing 80% triggers QUOTA_80 once
        val quota80 = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 2400, reelsEstimated = 82),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = duplicateElevated.updatedLedger,
            permissionGranted = true,
            nowMillis = t1 + 1_200_000L,
            timeZone = zone
        )
        assertEquals(1, quota80.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_80, quota80.notificationsToPost.first().thresholdKey)

        // Crossing 100% minute cap when reels < quota triggers QUOTA_100_MINUTES on Quota Reached channel
        val quota100Minutes = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 6100, reelsEstimated = 85),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = quota80.updatedLedger,
            permissionGranted = true,
            nowMillis = t1 + 1_800_000L,
            timeZone = zone
        )
        assertEquals(1, quota100Minutes.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_100_MINUTES, quota100Minutes.notificationsToPost.first().thresholdKey)
        assertEquals(ReelMeterNotificationChannels.CHANNEL_QUOTA_REACHED, quota100Minutes.notificationsToPost.first().channelId)

        // Repeated check after minute cap already fired stays suppressed
        val duplicateQuota = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 6400, reelsEstimated = 88),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = quota100Minutes.updatedLedger,
            permissionGranted = true,
            nowMillis = t1 + 2_400_000L,
            timeZone = zone
        )
        assertTrue(duplicateQuota.notificationsToPost.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 4. Midnight Reset & Timezone Change Handling
    // -------------------------------------------------------------------------

    @Test
    fun midnightReset_andTimezoneShift_resetDailyThresholdDeduplication() {
        val laZone = TimeZone.getTimeZone("America/Los_Angeles")
        val beforeMidnight = millisInZone(laZone, 2026, Calendar.DECEMBER, 1, 23, 55, 0)
        val afterMidnight = millisInZone(laZone, 2026, Calendar.DECEMBER, 2, 0, 5, 0)
        val prefs = UserPreferences(dailyReelQuota = 100, mindfulRemindersEnabled = false)

        // Day 1 at 23:55 -> triggers QUOTA_100_REELS
        val day1Key = TelemetryDateUtils.dateKeyFromMillis(beforeMidnight, laZone)
        assertEquals("2026-12-01", day1Key)
        val day1Decision = NotificationPolicyEngine.evaluate(
            today = sampleDaily(day1Key, fgSeconds = 3600, reelsEstimated = 105),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = beforeMidnight,
            timeZone = laZone
        )
        assertEquals(1, day1Decision.notificationsToPost.size)

        // Day 2 at 00:05 -> resets fired keys cleanly and evaluates new day
        val day2Key = TelemetryDateUtils.dateKeyFromMillis(afterMidnight, laZone)
        assertEquals("2026-12-02", day2Key)
        val day2Decision = NotificationPolicyEngine.evaluate(
            today = sampleDaily(day2Key, fgSeconds = 2600, reelsEstimated = 85),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = day1Decision.updatedLedger,
            permissionGranted = true,
            nowMillis = afterMidnight,
            timeZone = laZone
        )
        assertEquals("2026-12-02", day2Decision.evaluatedDateKey)
        assertEquals(1, day2Decision.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_80, day2Decision.notificationsToPost.first().thresholdKey)

        // Timezone shift: 2026-12-02 18:00 in Los Angeles is already 2026-12-03 in Asia/Tokyo
        val laEvening = millisInZone(laZone, 2026, Calendar.DECEMBER, 2, 18, 0, 0)
        val tokyoZone = TimeZone.getTimeZone("Asia/Tokyo")
        val tokyoDateKey = TelemetryDateUtils.dateKeyFromMillis(laEvening, tokyoZone)
        assertEquals("2026-12-03", tokyoDateKey)

        val tokyoDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily(tokyoDateKey, fgSeconds = 3700, reelsEstimated = 110),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = day2Decision.updatedLedger,
            permissionGranted = true,
            nowMillis = laEvening,
            timeZone = tokyoZone
        )
        assertEquals("2026-12-03", tokyoDecision.evaluatedDateKey)
        assertEquals(1, tokyoDecision.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_100_REELS, tokyoDecision.notificationsToPost.first().thresholdKey)
    }

    // -------------------------------------------------------------------------
    // 5. Quiet Hours Behavior
    // -------------------------------------------------------------------------

    @Test
    fun quietHours_suppressesOvernightWithoutConsumingThresholdEligibility() {
        val zone = TimeZone.getTimeZone("UTC")
        val prefs = UserPreferences(
            dailyReelQuota = 100,
            quietHoursEnabled = true,
            quietHoursStartHour = 22,
            quietHoursEndHour = 7
        )
        val lateNight = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 23, 30, 0)
        val earlyMorning = millisInZone(zone, 2026, Calendar.DECEMBER, 2, 6, 15, 0)
        val morningAllowed = millisInZone(zone, 2026, Calendar.DECEMBER, 2, 8, 0, 0)

        val lateDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily("2026-12-01", fgSeconds = 4000, reelsEstimated = 105),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = lateNight,
            timeZone = zone
        )
        assertTrue(lateDecision.notificationsToPost.isEmpty())
        assertTrue(lateDecision.updatedLedger.firedDailyThresholdKeys.isEmpty())
        assertTrue(lateDecision.suppressionReasons.any { it.contains("Quiet hours", ignoreCase = true) })

        val earlyDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily("2026-12-02", fgSeconds = 3600, reelsEstimated = 95),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = lateDecision.updatedLedger,
            permissionGranted = true,
            nowMillis = earlyMorning,
            timeZone = zone
        )
        assertTrue(earlyDecision.notificationsToPost.isEmpty())
        assertTrue(earlyDecision.updatedLedger.firedDailyThresholdKeys.isEmpty())

        // Once quiet hours end at 08:00, previously deferred threshold is still eligible and fires!
        val afterQuietDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily("2026-12-02", fgSeconds = 3600, reelsEstimated = 95),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = earlyDecision.updatedLedger,
            permissionGranted = true,
            nowMillis = morningAllowed,
            timeZone = zone
        )
        assertEquals(1, afterQuietDecision.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.QUOTA_80, afterQuietDecision.notificationsToPost.first().thresholdKey)
    }

    // -------------------------------------------------------------------------
    // 6. Cooldown & Dismissal Persistence Across Restarts
    // -------------------------------------------------------------------------

    @Test
    fun mindfulReminderCooldown_andDismissal_persistAcrossRepositoryInstances() = runTest {
        val zone = TimeZone.getTimeZone("UTC")
        val start = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 14, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(start, zone)

        val prefs = UserPreferences(
            dailyReelQuota = 200,
            dailyMinuteQuota = 200,
            quotaAlertsEnabled = false,
            mindfulRemindersEnabled = true,
            reminderCooldownMinutes = 60,
            softFrictionEnabled = true
        )
        val activeTracking = TrackingEngineState(
            isInstagramInForeground = true,
            activeSessionStartMillis = start - (25 * 60_000L)
        )
        val daily = sampleDaily(dateKey = dateKey, fgSeconds = 1800, reelsEstimated = 38)

        // 1. Initial mindful reminder fires on Mindful Reminders channel with Dismiss action
        val first = NotificationPolicyEngine.evaluate(
            today = daily,
            prefs = prefs,
            trackingState = activeTracking,
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = start,
            timeZone = zone
        )
        assertEquals(1, first.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.MINDFUL_REMINDER, first.notificationsToPost.first().thresholdKey)
        assertEquals(ReelMeterNotificationChannels.CHANNEL_MINDFUL_REMINDERS, first.notificationsToPost.first().channelId)
        assertTrue(first.notificationsToPost.first().includeDismissAction)

        // Persist across simulated restart using a fresh UserPreferencesRepository instance
        prefsRepo.saveNotificationLedgerState(first.updatedLedger)
        val newRepoInstance = UserPreferencesRepository(context)
        val reloadedLedger = newRepoInstance.getNotificationLedgerState()
        assertEquals(start, reloadedLedger.lastMindfulReminderAtMillis)

        // 2. Inside 60m cooldown (+20m) -> suppressed
        val withinCooldown = NotificationPolicyEngine.evaluate(
            today = daily,
            prefs = prefs,
            trackingState = activeTracking,
            interventionPersistence = InterventionPersistenceState(),
            ledger = reloadedLedger,
            permissionGranted = true,
            nowMillis = start + (20 * 60_000L),
            timeZone = zone
        )
        assertTrue(withinCooldown.notificationsToPost.isEmpty())
        assertTrue(withinCooldown.suppressionReasons.any { it.contains("cooldown", ignoreCase = true) })

        // 3. Simulate user tapping Dismiss action at +50m -> persists lastReminderDismissedAtMillis
        val dismissTime = start + (50 * 60_000L)
        ReelMeterNotificationManager.dismissReminderNotification(
            context = context,
            notificationId = ReelMeterNotificationChannels.NOTIF_ID_MINDFUL_REMINDER,
            nowMillis = dismissTime
        )
        val postDismissLedger = UserPreferencesRepository(context).getNotificationLedgerState()
        assertEquals(dismissTime, postDismissLedger.lastReminderDismissedAtMillis)

        // At +75m (past initial post cooldown, but only 25m after dismissal) -> still suppressed!
        val blockedByDismiss = NotificationPolicyEngine.evaluate(
            today = daily,
            prefs = prefs,
            trackingState = activeTracking,
            interventionPersistence = InterventionPersistenceState(),
            ledger = postDismissLedger,
            permissionGranted = true,
            nowMillis = start + (75 * 60_000L),
            timeZone = zone
        )
        assertTrue(blockedByDismiss.notificationsToPost.isEmpty())
        assertTrue(blockedByDismiss.suppressionReasons.any { it.contains("dismissal cooldown", ignoreCase = true) })

        // 4. Intentional continue cooldown from Reel Island MindfulInterventionEngine is also honored
        val afterDismissCooldown = dismissTime + (65 * 60_000L)
        val blockedByContinue = NotificationPolicyEngine.evaluate(
            today = daily,
            prefs = prefs,
            trackingState = activeTracking,
            interventionPersistence = InterventionPersistenceState(continueUntilMillis = afterDismissCooldown + 300_000L),
            ledger = postDismissLedger,
            permissionGranted = true,
            nowMillis = afterDismissCooldown,
            timeZone = zone
        )
        assertTrue(blockedByContinue.notificationsToPost.isEmpty())

        // 5. Once both cooldowns expire -> reminder becomes eligible again
        val afterAllCooldowns = NotificationPolicyEngine.evaluate(
            today = daily,
            prefs = prefs,
            trackingState = activeTracking,
            interventionPersistence = InterventionPersistenceState(),
            ledger = postDismissLedger,
            permissionGranted = true,
            nowMillis = afterDismissCooldown,
            timeZone = zone
        )
        assertEquals(1, afterAllCooldowns.notificationsToPost.size)
        assertEquals(NotificationThresholdKey.MINDFUL_REMINDER, afterAllCooldowns.notificationsToPost.first().thresholdKey)
    }

    // -------------------------------------------------------------------------
    // 7. Honest Estimated vs Manual/Verified Labels
    // -------------------------------------------------------------------------

    @Test
    fun notificationCopy_distinguishesEstimatedVsManualCountsHonesty() {
        val zone = TimeZone.getTimeZone("UTC")
        val now = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 17, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(now, zone)
        val prefs = UserPreferences(dailyReelQuota = 100, mindfulRemindersEnabled = false)

        // Purely Usage/Accessibility estimated telemetry: must be prefixed with ~ and "est."
        val estimatedDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily(dateKey, fgSeconds = 3200, estReelSeconds = 2100, reelsDetected = 0, reelsEstimated = 105),
            prefs = prefs,
            trackingState = TrackingEngineState(dailyEstimateSource = EstimateSource.USAGE_EVENTS_WITH_ACCESSIBILITY),
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = now,
            timeZone = zone
        )
        val estCandidate = estimatedDecision.notificationsToPost.single()
        assertTrue("Expected '~105 est.' in body: ${estCandidate.body}", estCandidate.body.contains("~105 est."))
        assertFalse("Must not label estimates as verified", estCandidate.body.contains("verified", ignoreCase = true))
        assertFalse("Must not label estimates as exact", estCandidate.body.contains("exact", ignoreCase = true))

        // Manual check-in telemetry: explicitly labeled "manual check-in Reels"
        val manualDecision = NotificationPolicyEngine.evaluate(
            today = sampleDaily(
                dateKey = dateKey,
                fgSeconds = 1200,
                estReelSeconds = 900,
                reelsDetected = 100,
                reelsEstimated = 0,
                accuracyTier = TelemetryAccuracyTier.MANUAL_LOG
            ),
            prefs = prefs,
            trackingState = TrackingEngineState(),
            interventionPersistence = InterventionPersistenceState(),
            ledger = NotificationLedgerState(),
            permissionGranted = true,
            nowMillis = now,
            timeZone = zone
        )
        val manualCandidate = manualDecision.notificationsToPost.single()
        assertTrue(manualCandidate.body.contains("100 manual check-in Reels"))
    }

    // -------------------------------------------------------------------------
    // 8. Deep-Link Routing & Posted Notification Actions
    // -------------------------------------------------------------------------

    @Test
    fun notificationIntentsAndRouteMapper_resolveExpectedDestinations() = runTest {
        val zone = TimeZone.getTimeZone("UTC")
        val now = millisInZone(zone, 2026, Calendar.DECEMBER, 1, 18, 0, 0)
        val dateKey = TelemetryDateUtils.dateKeyFromMillis(now, zone)

        // Route mapper verification (including cold launch / process death restoration)
        assertEquals(ReelMeterRoute.Home, NotificationRouteMapper.resolveTargetRoute(null))
        assertEquals(ReelMeterRoute.Home, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_HOME))
        assertEquals(ReelMeterRoute.Analytics, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_ANALYTICS))
        assertEquals(ReelMeterRoute.Insights, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_INSIGHTS))
        assertEquals(ReelMeterRoute.OpportunityCost, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_OPPORTUNITY))
        assertEquals(ReelMeterRoute.ReelIslandConfig, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_ISLAND))

        // Post a mindful reminder so both primary contentIntent + Dashboard/Analytics/Dismiss actions are populated
        prefsRepo.updateQuota(reelQuota = 200, minuteQuota = 200)
        prefsRepo.setQuotaAlertsEnabled(false)
        prefsRepo.setMindfulRemindersEnabled(true)
        prefsRepo.setSleepGuard(enabled = true, startHour = 17, endHour = 23)
        dao.upsertDaily(sampleDaily(dateKey = dateKey, fgSeconds = 900, reelsEstimated = 25))

        val decision = ReelMeterNotificationManager.evaluateAndNotify(context, nowMillis = now, timeZone = zone)
        assertEquals(1, decision.notificationsToPost.size)

        val posted = Shadows.shadowOf(notificationManager).allNotifications.single()
        val contentIntent = Shadows.shadowOf(posted.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, contentIntent.component?.className)
        assertEquals(MainActivity.ROUTE_EXTRA_INSIGHTS, contentIntent.getStringExtra(MainActivity.EXTRA_TARGET_ROUTE))

        assertEquals(3, posted.actions.size)
        assertEquals("View Dashboard", posted.actions[0].title.toString())
        assertEquals("View Analytics", posted.actions[1].title.toString())
        assertEquals("Dismiss", posted.actions[2].title.toString())

        val dashboardIntent = Shadows.shadowOf(posted.actions[0].actionIntent).savedIntent
        val analyticsIntent = Shadows.shadowOf(posted.actions[1].actionIntent).savedIntent
        val dismissIntent = Shadows.shadowOf(posted.actions[2].actionIntent).savedIntent

        assertEquals(MainActivity.ROUTE_EXTRA_HOME, dashboardIntent.getStringExtra(MainActivity.EXTRA_TARGET_ROUTE))
        assertEquals(MainActivity.ROUTE_EXTRA_ANALYTICS, analyticsIntent.getStringExtra(MainActivity.EXTRA_TARGET_ROUTE))
        assertEquals(NotificationActionReceiver.ACTION_DISMISS_REMINDER, dismissIntent.action)
        assertEquals(
            ReelMeterNotificationChannels.NOTIF_ID_MINDFUL_REMINDER,
            dismissIntent.getIntExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, -1)
        )
    }

    // -------------------------------------------------------------------------
    // 9. WorkManager Uniqueness, Constraints, Cancellation & Sync Separation
    // -------------------------------------------------------------------------

    @Test
    fun notificationScheduler_schedulesUniquePeriodicWorkerAndCancelsWhenMuted() {
        val workManager = WorkManager.getInstance(context)
        val prefs = UserPreferences(
            notificationsEnabled = true,
            quotaAlertsEnabled = true,
            mindfulRemindersEnabled = true,
            trackingPaused = false
        )

        // Schedule twice -> ExistingPeriodicWorkPolicy.KEEP preserves a single unique job
        NotificationScheduler.syncMonitoringSchedule(context, prefs, hasNotificationPermission = true)
        NotificationScheduler.syncMonitoringSchedule(context, prefs, hasNotificationPermission = true)

        val infos = workManager.getWorkInfosForUniqueWork(NotificationScheduler.UNIQUE_MONITOR_WORK_NAME).get()
        assertEquals(1, infos.size)
        val info = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertTrue(info.constraints.requiresBatteryNotLow())
        assertEquals(NetworkType.NOT_REQUIRED, info.constraints.requiredNetworkType)
        assertEquals(
            NotificationScheduler.MONITOR_INTERVAL_MINUTES * 60_000L,
            info.periodicityInfo?.repeatIntervalMillis
        )

        // Confirm completely distinct from Stage 6 TelemetrySyncWorker unique name
        assertFalse(
            NotificationScheduler.UNIQUE_MONITOR_WORK_NAME == "com.example.sync.TELEMETRY_SYNC_WORK"
        )

        // Disabling notifications or denying permission cancels the scheduled monitor cleanly
        NotificationScheduler.syncMonitoringSchedule(
            context,
            prefs.copy(notificationsEnabled = false),
            hasNotificationPermission = true
        )
        val afterDisable = workManager.getWorkInfosForUniqueWork(NotificationScheduler.UNIQUE_MONITOR_WORK_NAME).get()
        assertTrue(afterDisable.all { it.state == WorkInfo.State.CANCELLED })

        // Re-enable then revoke permission -> cancelled again
        NotificationScheduler.syncMonitoringSchedule(context, prefs, hasNotificationPermission = true)
        NotificationScheduler.syncMonitoringSchedule(context, prefs, hasNotificationPermission = false)
        val afterRevoke = workManager.getWorkInfosForUniqueWork(NotificationScheduler.UNIQUE_MONITOR_WORK_NAME).get()
        assertTrue(afterRevoke.all { it.state == WorkInfo.State.CANCELLED })
    }
}
