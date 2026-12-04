package com.example.data.notifications

import android.app.NotificationManager
import com.example.MainActivity
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.NotificationLedgerState
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.TrackingEngineState
import com.example.domain.intervention.InterventionPersistenceState
import com.example.domain.intervention.MindfulInterventionEngine
import java.util.TimeZone

object ReelMeterNotificationChannels {
    const val CHANNEL_DAILY_ALERTS = "daily_usage_alerts"
    const val CHANNEL_QUOTA_REACHED = "quota_reached"
    const val CHANNEL_MINDFUL_REMINDERS = "mindful_reminders"

    const val NOTIF_ID_DAILY_ALERT = 5101
    const val NOTIF_ID_QUOTA_REACHED = 5102
    const val NOTIF_ID_MINDFUL_REMINDER = 5103

    data class ChannelDefinition(
        val id: String,
        val name: String,
        val description: String,
        val importance: Int
    )

    val allChannels: List<ChannelDefinition> = listOf(
        ChannelDefinition(
            id = CHANNEL_DAILY_ALERTS,
            name = "Daily Usage Alerts",
            description = "Non-intrusive milestone alerts when approaching your daily Instagram or Reels targets.",
            importance = NotificationManager.IMPORTANCE_DEFAULT
        ),
        ChannelDefinition(
            id = CHANNEL_QUOTA_REACHED,
            name = "Quota Reached",
            description = "Notifies once per day when your configured daily Reel target or time cap is reached.",
            importance = NotificationManager.IMPORTANCE_HIGH
        ),
        ChannelDefinition(
            id = CHANNEL_MINDFUL_REMINDERS,
            name = "Mindful Reminders",
            description = "Optional cooldown-limited reminders for extended scrolling sessions and Sleep-Guard hours.",
            importance = NotificationManager.IMPORTANCE_DEFAULT
        )
    )
}

enum class NotificationThresholdKey {
    THRESHOLD_ELEVATED,
    QUOTA_80,
    QUOTA_100_REELS,
    QUOTA_100_MINUTES,
    MINDFUL_REMINDER
}

data class NotificationCandidate(
    val channelId: String,
    val notificationId: Int,
    val title: String,
    val body: String,
    val primaryRouteExtra: String,
    val includeDismissAction: Boolean,
    val thresholdKey: NotificationThresholdKey
)

data class NotificationPolicyDecision(
    val evaluatedDateKey: String,
    val notificationsToPost: List<NotificationCandidate>,
    val updatedLedger: NotificationLedgerState,
    val suppressionReasons: List<String>
)

/**
 * Pure-Kotlin, deterministic policy engine for Stage 8 notifications.
 *
 * Design invariants:
 * - Reuses MindfulInterventionEngine.evaluateQuotaAndPace & isHourInSleepWindow directly (zero duplicate math).
 * - Resets daily quota threshold dedup keys automatically when local calendar date changes (midnight or timezone shift).
 * - Never sends notifications on raw scroll events; only evaluates aggregated daily/session telemetry.
 * - Never labels estimated Reel counts as verified/exact measurements.
 * - Quiet hours silence notifications cleanly without prematurely consuming daily threshold eligibility.
 */
object NotificationPolicyEngine {

    const val MIN_EXTENDED_SESSION_MINUTES = 20
    const val MIN_REMINDER_COOLDOWN_MINUTES = 15

    fun evaluate(
        today: DailyTelemetryEntity?,
        prefs: UserPreferences,
        trackingState: TrackingEngineState,
        interventionPersistence: InterventionPersistenceState,
        ledger: NotificationLedgerState,
        permissionGranted: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): NotificationPolicyDecision {
        val currentDateKey = TelemetryDateUtils.dateKeyFromMillis(nowMillis, timeZone)
        val currentHour = TelemetryDateUtils.hourOfDayFromMillis(nowMillis, timeZone)

        // Midnight / timezone rollover always resets per-day threshold flags
        val dayRolledOver = ledger.lastEvaluatedDateKey != currentDateKey
        val activeDailyFiredKeys = if (dayRolledOver) {
            emptySet()
        } else {
            ledger.firedDailyThresholdKeys
        }
        val baseLedger = ledger.copy(
            lastEvaluatedDateKey = currentDateKey,
            firedDailyThresholdKeys = activeDailyFiredKeys
        )

        val suppressions = mutableListOf<String>()

        if (!prefs.notificationsEnabled) {
            suppressions += "Notifications disabled by user preference"
            return NotificationPolicyDecision(currentDateKey, emptyList(), baseLedger, suppressions)
        }
        if (!permissionGranted) {
            suppressions += "POST_NOTIFICATIONS permission denied or not granted"
            return NotificationPolicyDecision(currentDateKey, emptyList(), baseLedger, suppressions)
        }
        if (prefs.trackingPaused || trackingState.isTrackingPaused) {
            suppressions += "Telemetry tracking paused"
            return NotificationPolicyDecision(currentDateKey, emptyList(), baseLedger, suppressions)
        }
        if (prefs.quietHoursEnabled &&
            MindfulInterventionEngine.isHourInSleepWindow(
                hour = currentHour,
                startHour = prefs.quietHoursStartHour,
                endHour = prefs.quietHoursEndHour
            )
        ) {
            suppressions += "Quiet hours active (${prefs.quietHoursStartHour}:00–${prefs.quietHoursEndHour}:00)"
            return NotificationPolicyDecision(currentDateKey, emptyList(), baseLedger, suppressions)
        }

        val pace = MindfulInterventionEngine.evaluateQuotaAndPace(
            today = today,
            prefs = prefs,
            nowMillis = nowMillis,
            currentHourOfDay = currentHour
        )
        if (!pace.hasAnyUsage) {
            suppressions += "Zero usage recorded for $currentDateKey"
            return NotificationPolicyDecision(currentDateKey, emptyList(), baseLedger, suppressions)
        }

        val toPost = mutableListOf<NotificationCandidate>()
        val nextFiredKeys = activeDailyFiredKeys.toMutableSet()
        var nextLastReminderAt = baseLedger.lastMindfulReminderAtMillis
        var nextReminderReason = baseLedger.lastMindfulReminderReason

        // 1. Quota & Daily Usage Thresholds (highest-priority unfired tier wins per evaluation)
        if (prefs.quotaAlertsEnabled) {
            val summary = pace.formattedCountSummary()
            when {
                pace.reelQuotaReached && NotificationThresholdKey.QUOTA_100_REELS.name !in nextFiredKeys -> {
                    nextFiredKeys += NotificationThresholdKey.QUOTA_100_REELS.name
                    nextFiredKeys += NotificationThresholdKey.QUOTA_80.name
                    nextFiredKeys += NotificationThresholdKey.THRESHOLD_ELEVATED.name
                    toPost += NotificationCandidate(
                        channelId = ReelMeterNotificationChannels.CHANNEL_QUOTA_REACHED,
                        notificationId = ReelMeterNotificationChannels.NOTIF_ID_QUOTA_REACHED,
                        title = "Daily Reel target reached",
                        body = "Target: ${pace.dailyReelQuota} reels • Today: $summary.",
                        primaryRouteExtra = MainActivity.ROUTE_EXTRA_ANALYTICS,
                        includeDismissAction = false,
                        thresholdKey = NotificationThresholdKey.QUOTA_100_REELS
                    )
                }
                pace.minuteQuotaReached && NotificationThresholdKey.QUOTA_100_MINUTES.name !in nextFiredKeys -> {
                    nextFiredKeys += NotificationThresholdKey.QUOTA_100_MINUTES.name
                    nextFiredKeys += NotificationThresholdKey.QUOTA_80.name
                    nextFiredKeys += NotificationThresholdKey.THRESHOLD_ELEVATED.name
                    toPost += NotificationCandidate(
                        channelId = ReelMeterNotificationChannels.CHANNEL_QUOTA_REACHED,
                        notificationId = ReelMeterNotificationChannels.NOTIF_ID_QUOTA_REACHED,
                        title = "Daily Instagram time cap reached",
                        body = "Time cap: ${pace.dailyMinuteQuota}m • Today: $summary.",
                        primaryRouteExtra = MainActivity.ROUTE_EXTRA_ANALYTICS,
                        includeDismissAction = false,
                        thresholdKey = NotificationThresholdKey.QUOTA_100_MINUTES
                    )
                }
                (pace.reel80Reached || pace.minute80Reached) &&
                    NotificationThresholdKey.QUOTA_80.name !in nextFiredKeys &&
                    NotificationThresholdKey.QUOTA_100_REELS.name !in nextFiredKeys &&
                    NotificationThresholdKey.QUOTA_100_MINUTES.name !in nextFiredKeys -> {
                    nextFiredKeys += NotificationThresholdKey.QUOTA_80.name
                    nextFiredKeys += NotificationThresholdKey.THRESHOLD_ELEVATED.name
                    toPost += NotificationCandidate(
                        channelId = ReelMeterNotificationChannels.CHANNEL_DAILY_ALERTS,
                        notificationId = ReelMeterNotificationChannels.NOTIF_ID_DAILY_ALERT,
                        title = "Approaching your daily limit (${pace.maxQuotaPercent}%)",
                        body = "Today: $summary against ${pace.dailyReelQuota} reel / ${pace.dailyMinuteQuota}m target.",
                        primaryRouteExtra = MainActivity.ROUTE_EXTRA_HOME,
                        includeDismissAction = false,
                        thresholdKey = NotificationThresholdKey.QUOTA_80
                    )
                }
                pace.baseTier >= 2 &&
                    NotificationThresholdKey.THRESHOLD_ELEVATED.name !in nextFiredKeys &&
                    NotificationThresholdKey.QUOTA_80.name !in nextFiredKeys &&
                    NotificationThresholdKey.QUOTA_100_REELS.name !in nextFiredKeys &&
                    NotificationThresholdKey.QUOTA_100_MINUTES.name !in nextFiredKeys -> {
                    nextFiredKeys += NotificationThresholdKey.THRESHOLD_ELEVATED.name
                    toPost += NotificationCandidate(
                        channelId = ReelMeterNotificationChannels.CHANNEL_DAILY_ALERTS,
                        notificationId = ReelMeterNotificationChannels.NOTIF_ID_DAILY_ALERT,
                        title = "Elevated Instagram pace today",
                        body = "Today: $summary (crossed your ${prefs.emojiThresholds.normalized().moderateMax} pace mark).",
                        primaryRouteExtra = MainActivity.ROUTE_EXTRA_HOME,
                        includeDismissAction = false,
                        thresholdKey = NotificationThresholdKey.THRESHOLD_ELEVATED
                    )
                }
            }
        } else {
            suppressions += "Quota alerts muted"
        }

        // 2. Mindful Reminders (only when no quota/usage alert was just fired in the same cycle)
        if (prefs.mindfulRemindersEnabled && toPost.isEmpty()) {
            val activeSessionMinutes = if (trackingState.isInstagramInForeground && trackingState.activeSessionStartMillis > 0L) {
                ((nowMillis - trackingState.activeSessionStartMillis).coerceAtLeast(0L) / 60_000L).toInt()
            } else {
                0
            }

            val reminderReason = when {
                pace.sleepGuardActive -> "SLEEP_GUARD_WINDOW"
                activeSessionMinutes >= MIN_EXTENDED_SESSION_MINUTES -> "EXTENDED_SESSION"
                prefs.softFrictionEnabled && pace.baseTier >= 1 && trackingState.isInstagramInForeground -> "SOFT_FRICTION_PACE"
                pace.estReelMinutes >= 30 && trackingState.isInstagramInForeground -> "EXTENDED_REEL_ESTIMATE"
                else -> null
            }

            if (reminderReason != null) {
                val cooldownMs = prefs.reminderCooldownMinutes
                    .coerceAtLeast(MIN_REMINDER_COOLDOWN_MINUTES) * 60_000L
                val sinceLastPosted = if (baseLedger.lastMindfulReminderAtMillis > 0L) {
                    nowMillis - baseLedger.lastMindfulReminderAtMillis
                } else {
                    Long.MAX_VALUE
                }
                val sinceLastDismissed = if (baseLedger.lastReminderDismissedAtMillis > 0L) {
                    nowMillis - baseLedger.lastReminderDismissedAtMillis
                } else {
                    Long.MAX_VALUE
                }
                val continueCooldownActive = nowMillis < interventionPersistence.continueUntilMillis
                val overlayDismissCooldownActive = interventionPersistence.lastDismissedAtMillis > 0L &&
                    (nowMillis - interventionPersistence.lastDismissedAtMillis) in 0L until MindfulInterventionEngine.DEFAULT_COOLDOWN_MS

                when {
                    continueCooldownActive ->
                        suppressions += "Intentional continue cooldown active"
                    overlayDismissCooldownActive ->
                        suppressions += "Mindful prompt recently dismissed"
                    sinceLastPosted in 0L until cooldownMs ->
                        suppressions += "Mindful reminder cooldown active"
                    sinceLastDismissed in 0L until cooldownMs ->
                        suppressions += "Notification reminder dismissal cooldown active"
                    else -> {
                        val summary = pace.formattedCountSummary()
                        val (title, body) = when (reminderReason) {
                            "SLEEP_GUARD_WINDOW" ->
                                "Sleep-Guard wind-down check-in" to
                                    "You're browsing during Sleep-Guard hours ($summary). Ready to rest your eyes?"
                            "EXTENDED_SESSION" ->
                                "Mindful break (${activeSessionMinutes}m session)" to
                                    "You've been on Instagram for ~${activeSessionMinutes}m ($summary). Step away if you're done."
                            else ->
                                "Intentional scroll check-in" to
                                    "Today: $summary. A brief pause helps reset focus."
                        }
                        nextLastReminderAt = nowMillis
                        nextReminderReason = reminderReason
                        toPost += NotificationCandidate(
                            channelId = ReelMeterNotificationChannels.CHANNEL_MINDFUL_REMINDERS,
                            notificationId = ReelMeterNotificationChannels.NOTIF_ID_MINDFUL_REMINDER,
                            title = title,
                            body = body,
                            primaryRouteExtra = MainActivity.ROUTE_EXTRA_INSIGHTS,
                            includeDismissAction = true,
                            thresholdKey = NotificationThresholdKey.MINDFUL_REMINDER
                        )
                    }
                }
            }
        } else if (!prefs.mindfulRemindersEnabled) {
            suppressions += "Mindful reminders muted"
        }

        return NotificationPolicyDecision(
            evaluatedDateKey = currentDateKey,
            notificationsToPost = toPost,
            updatedLedger = baseLedger.copy(
                firedDailyThresholdKeys = nextFiredKeys,
                lastMindfulReminderAtMillis = nextLastReminderAt,
                lastMindfulReminderReason = nextReminderReason
            ),
            suppressionReasons = suppressions
        )
    }
}
