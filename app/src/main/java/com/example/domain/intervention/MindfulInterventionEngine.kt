package com.example.domain.intervention

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.effectiveReelCount
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.TrackingEngineState
import java.util.Calendar
import kotlin.math.roundToInt

enum class InterventionSeverity {
    NONE,
    GENTLE_AWARENESS,
    PAUSE_AND_REFLECT,
    MINDFUL_CHECK_IN
}

enum class InterventionTriggerReason {
    NONE,
    THRESHOLD_MODERATE,
    THRESHOLD_HIGH,
    THRESHOLD_URGENT,
    DAILY_REEL_QUOTA,
    DAILY_MINUTE_QUOTA,
    SLEEP_GUARD_WINDOW
}

data class InterventionPersistenceState(
    val lastDismissedAtMillis: Long = 0L,
    val dismissedSessionStartMillis: Long = 0L,
    val dismissedTierIndex: Int = -1,
    val continueUntilMillis: Long = 0L,
    val lastAcknowledgedTierIndex: Int = -1,
    val acknowledgedSessionStartMillis: Long = 0L
)

data class MindfulInterventionEvaluation(
    val shouldShowPrompt: Boolean,
    val severity: InterventionSeverity,
    val triggerReason: InterventionTriggerReason,
    val tierIndex: Int,
    val headline: String,
    val message: String,
    val suggestedBreakSeconds: Int,
    val quotaPercent: Int,
    val cooldownRemainingMillis: Long,
    val isSleepGuardActive: Boolean,
    val suppressionReason: String? = null
)

data class QuotaAndPaceEvaluation(
    val hasAnyUsage: Boolean,
    val fgSeconds: Int,
    val estReelSeconds: Int,
    val fgMinutes: Int,
    val estReelMinutes: Int,
    val effectiveReels: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int,
    val baseTier: Int,
    val dailyReelQuota: Int,
    val dailyMinuteQuota: Int,
    val reelQuotaPercent: Int,
    val minuteQuotaPercent: Int,
    val maxQuotaPercent: Int,
    val reel80Reached: Boolean,
    val minute80Reached: Boolean,
    val reelQuotaReached: Boolean,
    val minuteQuotaReached: Boolean,
    val sleepGuardActive: Boolean
) {
    fun formattedCountSummary(): String {
        return when {
            reelsDetected > 0 && reelsEstimated > 0 ->
                "~$reelsEstimated est. • $reelsDetected manual check-in Reels ($fgMinutes min IG)"
            reelsDetected > 0 ->
                "$reelsDetected manual check-in Reels ($fgMinutes min IG)"
            else ->
                "~$reelsEstimated est. Reels (~${estReelMinutes}m est. Reels • $fgMinutes min IG)"
        }
    }
}

/**
 * Pure-Kotlin, deterministic engine that evaluates when Reel Island or Stage 8
 * notifications should trigger a non-judgmental mindful prompt based on real
 * telemetry, EmojiThresholds, Sleep-Guard / Quota settings, and persisted state.
 *
 * Never auto-blocks or force-closes Instagram.
 */
object MindfulInterventionEngine {

    const val DEFAULT_COOLDOWN_MS = 15 * 60_000L

    fun evaluateQuotaAndPace(
        today: DailyTelemetryEntity?,
        prefs: UserPreferences,
        nowMillis: Long = System.currentTimeMillis(),
        currentHourOfDay: Int = hourOfDayFromMillis(nowMillis)
    ): QuotaAndPaceEvaluation {
        val fgSeconds = today?.instagramForegroundSeconds?.coerceAtLeast(0) ?: 0
        val estReelSeconds = today?.estimatedReelSeconds?.coerceAtLeast(0) ?: 0
        val reelsDetected = today?.reelsDetected?.coerceAtLeast(0) ?: 0
        val reelsEstimated = today?.reelsEstimated?.coerceAtLeast(0) ?: 0
        val effectiveReels = today?.effectiveReelCount()?.coerceAtLeast(0) ?: 0
        val hasAnyUsage = fgSeconds > 0 || estReelSeconds > 0 || effectiveReels > 0

        val thresholds = prefs.emojiThresholds.normalized()
        val baseTier = ReelIslandVisibilityPolicy.tierIndexFor(effectiveReels, thresholds)
        val reelQuota = prefs.dailyReelQuota.coerceAtLeast(1)
        val minuteQuota = prefs.dailyMinuteQuota.coerceAtLeast(1)
        val fgMinutes = fgSeconds / 60
        val estReelMinutes = estReelSeconds / 60
        val reelQuotaPercent = ((effectiveReels.toFloat() / reelQuota.toFloat()) * 100f).roundToInt()
        val minuteQuotaPercent = ((fgMinutes.toFloat() / minuteQuota.toFloat()) * 100f).roundToInt()

        val sleepGuardActive = prefs.sleepGuardEnabled && isHourInSleepWindow(
            hour = currentHourOfDay,
            startHour = prefs.sleepGuardStartHour,
            endHour = prefs.sleepGuardEndHour
        ) && fgSeconds >= 60

        return QuotaAndPaceEvaluation(
            hasAnyUsage = hasAnyUsage,
            fgSeconds = fgSeconds,
            estReelSeconds = estReelSeconds,
            fgMinutes = fgMinutes,
            estReelMinutes = estReelMinutes,
            effectiveReels = effectiveReels,
            reelsDetected = reelsDetected,
            reelsEstimated = reelsEstimated,
            baseTier = baseTier,
            dailyReelQuota = reelQuota,
            dailyMinuteQuota = minuteQuota,
            reelQuotaPercent = reelQuotaPercent,
            minuteQuotaPercent = minuteQuotaPercent,
            maxQuotaPercent = maxOf(reelQuotaPercent, minuteQuotaPercent),
            reel80Reached = prefs.quotaAlertsEnabled && reelQuotaPercent >= 80,
            minute80Reached = prefs.quotaAlertsEnabled && minuteQuotaPercent >= 80,
            reelQuotaReached = prefs.quotaAlertsEnabled && effectiveReels >= reelQuota,
            minuteQuotaReached = prefs.quotaAlertsEnabled && fgMinutes >= minuteQuota,
            sleepGuardActive = sleepGuardActive
        )
    }

    fun evaluate(
        today: DailyTelemetryEntity?,
        prefs: UserPreferences,
        engineState: TrackingEngineState,
        persistence: InterventionPersistenceState,
        nowMillis: Long = System.currentTimeMillis(),
        currentHourOfDay: Int = hourOfDayFromMillis(nowMillis),
        cooldownMillis: Long = DEFAULT_COOLDOWN_MS
    ): MindfulInterventionEvaluation {
        if (!prefs.reelIslandEnabled ||
            !engineState.isInstagramInstalled ||
            engineState.isTrackingPaused ||
            !engineState.usageAccessGranted
        ) {
            return none(
                suppressionReason = "Telemetry tracking paused or unavailable"
            )
        }

        val pace = evaluateQuotaAndPace(
            today = today,
            prefs = prefs,
            nowMillis = nowMillis,
            currentHourOfDay = currentHourOfDay
        )

        if (!pace.hasAnyUsage) {
            return none(
                suppressionReason = "Zero usage recorded today"
            )
        }

        val fgMinutes = pace.fgMinutes
        val estReelMinutes = pace.estReelMinutes
        val effectiveReels = pace.effectiveReels
        val reelQuota = pace.dailyReelQuota
        val quotaPercent = pace.reelQuotaPercent
        val sleepGuardActive = pace.sleepGuardActive

        val (effectiveTier, reason) = resolveTierAndReason(
            baseTier = pace.baseTier,
            reelQuotaReached = pace.reelQuotaReached,
            minuteQuotaReached = pace.minuteQuotaReached,
            sleepGuardActive = sleepGuardActive
        )

        if (effectiveTier <= 0) {
            return none(
                quotaPercent = quotaPercent,
                isSleepGuardActive = sleepGuardActive,
                suppressionReason = "Within mindful pace threshold"
            )
        }

        val activeSessionStart = engineState.activeSessionStartMillis

        // Check active "Continue Intentionally" cooldown first
        val continueRemaining = (persistence.continueUntilMillis - nowMillis).coerceAtLeast(0L)
        if (continueRemaining > 0L && effectiveTier <= persistence.lastAcknowledgedTierIndex) {
            return MindfulInterventionEvaluation(
                shouldShowPrompt = false,
                severity = severityForTier(effectiveTier),
                triggerReason = reason,
                tierIndex = effectiveTier,
                headline = "",
                message = "",
                suggestedBreakSeconds = suggestedPauseSeconds(prefs),
                quotaPercent = quotaPercent,
                cooldownRemainingMillis = continueRemaining,
                isSleepGuardActive = sleepGuardActive,
                suppressionReason = "Intentional continue cooldown active"
            )
        }

        // Check dismissal suppression:
        // Suppresses same/lower tier within the same session until cooldown expires OR a new session begins.
        val isSameSessionAsDismissed = activeSessionStart > 0L &&
            activeSessionStart == persistence.dismissedSessionStartMillis
        val dismissElapsed = nowMillis - persistence.lastDismissedAtMillis
        val withinDismissCooldown = persistence.lastDismissedAtMillis > 0L &&
            dismissElapsed in 0L until cooldownMillis
        val dismissedSameOrHigherTier = effectiveTier <= persistence.dismissedTierIndex

        val suppressForDismissal = when {
            activeSessionStart <= 0L -> withinDismissCooldown && dismissedSameOrHigherTier
            isSameSessionAsDismissed -> withinDismissCooldown && dismissedSameOrHigherTier
            else -> false // New Instagram session allows re-trigger cleanly
        }

        if (suppressForDismissal) {
            val remaining = (cooldownMillis - dismissElapsed).coerceAtLeast(0L)
            return MindfulInterventionEvaluation(
                shouldShowPrompt = false,
                severity = severityForTier(effectiveTier),
                triggerReason = reason,
                tierIndex = effectiveTier,
                headline = "",
                message = "",
                suggestedBreakSeconds = suggestedPauseSeconds(prefs),
                quotaPercent = quotaPercent,
                cooldownRemainingMillis = remaining,
                isSleepGuardActive = sleepGuardActive,
                suppressionReason = "Dismissed for current tier/session"
            )
        }

        val severity = severityForTier(effectiveTier)
        val breakSec = suggestedPauseSeconds(prefs)
        val (headline, message) = buildCopy(
            reason = reason,
            effectiveReels = effectiveReels,
            estReelMinutes = estReelMinutes,
            fgMinutes = fgMinutes,
            dailyReelQuota = reelQuota,
            breakSeconds = breakSec
        )

        return MindfulInterventionEvaluation(
            shouldShowPrompt = true,
            severity = severity,
            triggerReason = reason,
            tierIndex = effectiveTier,
            headline = headline,
            message = message,
            suggestedBreakSeconds = breakSec,
            quotaPercent = quotaPercent,
            cooldownRemainingMillis = 0L,
            isSleepGuardActive = sleepGuardActive,
            suppressionReason = null
        )
    }

    private fun resolveTierAndReason(
        baseTier: Int,
        reelQuotaReached: Boolean,
        minuteQuotaReached: Boolean,
        sleepGuardActive: Boolean
    ): Pair<Int, InterventionTriggerReason> {
        return when {
            sleepGuardActive && baseTier < 3 -> 3 to InterventionTriggerReason.SLEEP_GUARD_WINDOW
            sleepGuardActive -> 3 to InterventionTriggerReason.SLEEP_GUARD_WINDOW
            reelQuotaReached -> 3 to InterventionTriggerReason.DAILY_REEL_QUOTA
            minuteQuotaReached -> 3 to InterventionTriggerReason.DAILY_MINUTE_QUOTA
            baseTier >= 3 -> 3 to InterventionTriggerReason.THRESHOLD_URGENT
            baseTier == 2 -> 2 to InterventionTriggerReason.THRESHOLD_HIGH
            baseTier == 1 -> 1 to InterventionTriggerReason.THRESHOLD_MODERATE
            else -> 0 to InterventionTriggerReason.NONE
        }
    }

    private fun severityForTier(tierIndex: Int): InterventionSeverity {
        return when {
            tierIndex >= 3 -> InterventionSeverity.MINDFUL_CHECK_IN
            tierIndex == 2 -> InterventionSeverity.PAUSE_AND_REFLECT
            tierIndex == 1 -> InterventionSeverity.GENTLE_AWARENESS
            else -> InterventionSeverity.NONE
        }
    }

    private fun suggestedPauseSeconds(prefs: UserPreferences): Int {
        return if (prefs.softFrictionEnabled) {
            prefs.breathingDelaySeconds.roundToInt().coerceIn(3, 10)
        } else {
            5
        }
    }

    private fun buildCopy(
        reason: InterventionTriggerReason,
        effectiveReels: Int,
        estReelMinutes: Int,
        fgMinutes: Int,
        dailyReelQuota: Int,
        breakSeconds: Int
    ): Pair<String, String> {
        val timeNote = "~${estReelMinutes}m est. Reels (${fgMinutes}m IG total)"
        return when (reason) {
            InterventionTriggerReason.THRESHOLD_MODERATE ->
                "Gentle pace awareness" to
                    "~$effectiveReels est. Reels today ($timeNote). Checking in so your scroll stays intentional."
            InterventionTriggerReason.THRESHOLD_HIGH ->
                "Time for a quick breather?" to
                    "~$effectiveReels est. Reels today ($timeNote). Take a ${breakSeconds}s breath or continue intentionally."
            InterventionTriggerReason.THRESHOLD_URGENT ->
                "High scroll volume check-in" to
                    "~$effectiveReels est. Reels today ($timeNote). Stepping away for a moment can reset your focus."
            InterventionTriggerReason.DAILY_REEL_QUOTA ->
                "Daily Reel target reached" to
                    "You've reached ~$effectiveReels of your $dailyReelQuota Reel target ($timeNote). Ready to wrap up?"
            InterventionTriggerReason.DAILY_MINUTE_QUOTA ->
                "Daily Instagram time target reached" to
                    "$fgMinutes min on Instagram today ($timeNote). Consider switching to a restorative break."
            InterventionTriggerReason.SLEEP_GUARD_WINDOW ->
                "Sleep-Guard wind-down window" to
                    "You're scrolling during your Sleep-Guard hours ($timeNote). A short break now protects tonight's rest."
            InterventionTriggerReason.NONE -> "" to ""
        }
    }

    fun isHourInSleepWindow(hour: Int, startHour: Int, endHour: Int): Boolean {
        val h = hour.coerceIn(0, 23)
        val s = startHour.coerceIn(0, 23)
        val e = endHour.coerceIn(0, 23)
        if (s == e) return false
        return if (s < e) {
            h in s until e
        } else {
            h >= s || h < e
        }
    }

    private fun hourOfDayFromMillis(millis: Long): Int {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        return cal.get(Calendar.HOUR_OF_DAY)
    }

    private fun none(
        quotaPercent: Int = 0,
        isSleepGuardActive: Boolean = false,
        suppressionReason: String
    ): MindfulInterventionEvaluation {
        return MindfulInterventionEvaluation(
            shouldShowPrompt = false,
            severity = InterventionSeverity.NONE,
            triggerReason = InterventionTriggerReason.NONE,
            tierIndex = 0,
            headline = "",
            message = "",
            suggestedBreakSeconds = 5,
            quotaPercent = quotaPercent,
            cooldownRemainingMillis = 0L,
            isSleepGuardActive = isSleepGuardActive,
            suppressionReason = suppressionReason
        )
    }
}
