package com.example.domain.intervention

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.estimatedReelMinutes
import com.example.data.local.resolvedAccuracyTier
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus

enum class OverlayHiddenReason {
    VISIBLE,
    ISLAND_DISABLED,
    OVERLAY_PERMISSION_REVOKED,
    USAGE_ACCESS_REVOKED,
    INSTAGRAM_NOT_INSTALLED,
    TRACKING_PAUSED,
    INSTAGRAM_NOT_FOREGROUND,
    SCREEN_OFF,
    KEYGUARD_LOCKED
}

data class OverlayVisibilityInput(
    val reelIslandEnabled: Boolean,
    val overlayPermissionGranted: Boolean,
    val usageAccessGranted: Boolean,
    val isInstagramInstalled: Boolean,
    val isTrackingPaused: Boolean,
    val isInstagramInForeground: Boolean,
    val isScreenInteractive: Boolean,
    val isKeyguardLocked: Boolean
)

data class OverlayVisibilityDecision(
    val shouldShowOverlay: Boolean,
    val shouldKeepServiceRunning: Boolean,
    val hiddenReason: OverlayHiddenReason
)

/**
 * Pure-Kotlin policy governing when ReelIslandOverlayService should stay alive
 * and when the floating WindowManager overlay should actually be attached/visible.
 */
object ReelIslandVisibilityPolicy {

    fun evaluate(input: OverlayVisibilityInput): OverlayVisibilityDecision {
        val hiddenReason = when {
            !input.reelIslandEnabled -> OverlayHiddenReason.ISLAND_DISABLED
            !input.overlayPermissionGranted -> OverlayHiddenReason.OVERLAY_PERMISSION_REVOKED
            !input.isInstagramInstalled -> OverlayHiddenReason.INSTAGRAM_NOT_INSTALLED
            input.isTrackingPaused -> OverlayHiddenReason.TRACKING_PAUSED
            !input.usageAccessGranted -> OverlayHiddenReason.USAGE_ACCESS_REVOKED
            !input.isScreenInteractive -> OverlayHiddenReason.SCREEN_OFF
            input.isKeyguardLocked -> OverlayHiddenReason.KEYGUARD_LOCKED
            !input.isInstagramInForeground -> OverlayHiddenReason.INSTAGRAM_NOT_FOREGROUND
            else -> OverlayHiddenReason.VISIBLE
        }

        val shouldKeepServiceRunning = input.reelIslandEnabled &&
            input.overlayPermissionGranted &&
            input.isInstagramInstalled &&
            !input.isTrackingPaused &&
            input.usageAccessGranted

        val shouldShowOverlay = shouldKeepServiceRunning &&
            input.isScreenInteractive &&
            !input.isKeyguardLocked &&
            input.isInstagramInForeground

        return OverlayVisibilityDecision(
            shouldShowOverlay = shouldShowOverlay,
            shouldKeepServiceRunning = shouldKeepServiceRunning,
            hiddenReason = hiddenReason
        )
    }

    fun tierIndexFor(count: Int, thresholds: EmojiThresholds): Int {
        val safe = count.coerceAtLeast(0)
        val norm = thresholds.normalized()
        return when {
            safe <= norm.lowMax -> 0
            safe <= norm.moderateMax -> 1
            safe <= norm.highMax -> 2
            else -> 3
        }
    }
}

/**
 * Pure-Kotlin formatted snapshot for the Reel Island pill & expanded HUD card.
 * Keeps Instagram foreground time strictly separate from estimated Reel time,
 * and keeps verified Reel detections separate from Accessibility/Usage estimates.
 */
data class ReelIslandDisplaySnapshot(
    val todayEstimatedReelSeconds: Int,
    val todayEstimatedReelMinutes: Int,
    val todayInstagramForegroundSeconds: Int,
    val todayInstagramForegroundMinutes: Int,
    val reelsEstimated: Int,
    val reelsDetected: Int,
    val effectiveReelsCount: Int,
    val tierIndex: Int,
    val statusEmoji: String,
    val statusLabel: String,
    val accuracyLabel: String,
    val isEstimated: Boolean,
    val hasTelemetry: Boolean,
    val isInstagramInForeground: Boolean,
    val compactPillText: String,
    val foregroundTimeLabel: String,
    val estimatedReelTimeLabel: String,
    val countBreakdownLabel: String,
    val detectionConfidencePercent: Int = 0
) {
    companion object {
        fun from(
            today: DailyTelemetryEntity?,
            prefs: UserPreferences,
            engineState: TrackingEngineState
        ): ReelIslandDisplaySnapshot {
            val fgSeconds = today?.instagramForegroundSeconds?.coerceAtLeast(0) ?: 0
            val estReelSeconds = today?.estimatedReelSeconds?.coerceAtLeast(0) ?: 0
            val fgMinutes = today?.effectiveInstagramMinutes() ?: 0
            val estReelMinutes = today?.estimatedReelMinutes() ?: 0
            val reelsEst = today?.reelsEstimated?.coerceAtLeast(0) ?: 0
            val reelsDet = today?.reelsDetected?.coerceAtLeast(0) ?: 0
            val effectiveCount = today?.effectiveReelCount() ?: 0
            val hasTelemetry = fgSeconds > 0 || estReelSeconds > 0 || effectiveCount > 0

            val thresholds = prefs.emojiThresholds.normalized()
            val tierIndex = ReelIslandVisibilityPolicy.tierIndexFor(effectiveCount, thresholds)
            val emoji = thresholds.emojiFor(effectiveCount)
            val statusLabel = thresholds.labelFor(effectiveCount)

            val resolvedAccuracy = when {
                today != null -> today.resolvedAccuracyTier()
                engineState.accessibilityEnabled && engineState.usageAccessGranted ->
                    TelemetryAccuracyTier.SIGNAL_ASSISTED
                engineState.usageAccessGranted -> TelemetryAccuracyTier.USAGE_ESTIMATE
                else -> TelemetryAccuracyTier.UNAVAILABLE
            }

            val confidencePercent = when {
                (today?.detectionConfidencePercent ?: 0) > 0 -> today!!.detectionConfidencePercent
                engineState.dailyConfidencePercent > 0 -> engineState.dailyConfidencePercent
                resolvedAccuracy == TelemetryAccuracyTier.MANUAL_LOG && reelsDet > 0 -> 100
                resolvedAccuracy == TelemetryAccuracyTier.SIGNAL_ASSISTED -> 75
                resolvedAccuracy == TelemetryAccuracyTier.USAGE_ESTIMATE -> if (engineState.usedFallbackAggregate) 35 else 55
                else -> 0
            }

            val accuracyLabel = when (resolvedAccuracy) {
                TelemetryAccuracyTier.MANUAL_LOG -> "Manual check-in"
                TelemetryAccuracyTier.SIGNAL_ASSISTED -> "Est. (Usage + Signal)"
                TelemetryAccuracyTier.USAGE_ESTIMATE ->
                    if (engineState.usedFallbackAggregate) "Est. (Fallback)" else "Est. (Usage)"
                TelemetryAccuracyTier.UNAVAILABLE -> "Tracking unavailable"
            }

            val isEstimated = resolvedAccuracy.isEstimatedOnly

            val compactText = formatCompactPillText(
                effectiveCount = effectiveCount,
                trackingStatus = engineState.trackingStatus
            )

            val fgTimeLabel = formatCompactDuration(fgSeconds, fgMinutes)
            val reelTimeLabel = formatCompactDuration(estReelSeconds, estReelMinutes)

            val countBreakdown = when {
                !hasTelemetry -> "No Reels activity logged today"
                reelsDet > 0 && reelsEst > 0 -> "~$reelsEst est. • $reelsDet manual/det"
                reelsDet > 0 -> "$reelsDet manual check-in Reels"
                else -> "~$reelsEst estimated Reels"
            }

            return ReelIslandDisplaySnapshot(
                todayEstimatedReelSeconds = estReelSeconds,
                todayEstimatedReelMinutes = estReelMinutes,
                todayInstagramForegroundSeconds = fgSeconds,
                todayInstagramForegroundMinutes = fgMinutes,
                reelsEstimated = reelsEst,
                reelsDetected = reelsDet,
                effectiveReelsCount = effectiveCount,
                tierIndex = tierIndex,
                statusEmoji = emoji,
                statusLabel = statusLabel,
                accuracyLabel = accuracyLabel,
                isEstimated = isEstimated,
                hasTelemetry = hasTelemetry,
                isInstagramInForeground = engineState.isInstagramInForeground,
                compactPillText = compactText,
                foregroundTimeLabel = fgTimeLabel,
                estimatedReelTimeLabel = reelTimeLabel,
                countBreakdownLabel = countBreakdown,
                detectionConfidencePercent = confidencePercent
            )
        }

        fun formatCompactPillText(effectiveCount: Int, trackingStatus: TrackingStatus): String {
            return when (trackingStatus) {
                TrackingStatus.INSTAGRAM_NOT_INSTALLED -> "No IG"
                TrackingStatus.PERMISSION_UNAVAILABLE -> if (effectiveCount > 0) "$effectiveCount*" else "Grant"
                TrackingStatus.TRACKING_PAUSED -> if (effectiveCount > 0) "$effectiveCount ⏸" else "Paused"
                TrackingStatus.USAGE_BASED,
                TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE,
                TrackingStatus.ESTIMATED -> if (effectiveCount > 0) "~$effectiveCount" else "0"
            }
        }

        private fun formatCompactDuration(seconds: Int, fallbackMinutes: Int): String {
            if (seconds <= 0) return "0m"
            if (seconds < 60) return "${seconds}s"
            val mins = (seconds / 60).coerceAtLeast(fallbackMinutes)
            val h = mins / 60
            val m = mins % 60
            return if (h > 0) "${h}h ${m}m" else "${m}m"
        }
    }
}

/**
 * Snapshot key used by ReelIslandOverlayService to skip redundant WindowManager
 * layout updates and background drawable allocations when visual configuration is unchanged.
 */
data class OverlayLayoutRenderKey(
    val alignment: IslandAlignment,
    val opacity: Float,
    val scale: IslandScale,
    val tierIndex: Int,
    val isExpanded: Boolean,
    val showInterventionCard: Boolean
)
