package com.example.data.telemetry

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Per-day authoritative source breakdown used to reconcile UsageEvents sessions,
 * INTERVAL_DAILY aggregate fallbacks, optional Accessibility-assisted estimates,
 * and manual check-ins idempotently without double-counting.
 */
@Serializable
data class DailySourceSnapshot(
    val dateKey: String,
    val eventForegroundSeconds: Int = 0,
    val eventEstimatedReelSeconds: Int = 0,
    val eventReelsEstimated: Int = 0,
    val fallbackAggregateSeconds: Int = 0,
    val accessibilityEstimatedReels: Int = 0,
    val pendingSessionAccessibilityReels: Int = 0,
    val pendingHourlyAccessibilityReels: Map<Int, Int> = emptyMap(),
    val manualForegroundSeconds: Int = 0,
    val manualEstimatedReelSeconds: Int = 0,
    val manualReels: Int = 0,
    val sessionsCount: Int = 0,
    val longestSessionSeconds: Int = 0,
    val suppressedScrollEvents: Int = 0,
    val meanSignalConfidence: Float = 0f,
    val detectionConfidencePercent: Int = 0,
    val lastEstimateSource: String = EstimateSource.NONE
)

object EstimateSource {
    const val NONE = "NONE"
    const val USAGE_EVENTS = "USAGE_EVENTS"
    const val USAGE_STATS_AGGREGATE = "USAGE_STATS_AGGREGATE"
    const val ACCESSIBILITY_SIGNAL_ESTIMATE = "ACCESSIBILITY_SIGNAL_ESTIMATE"
    const val USAGE_EVENTS_WITH_ACCESSIBILITY = "USAGE_EVENTS+ACCESSIBILITY_SIGNAL_ESTIMATE"
    const val MANUAL_CHECK_IN = "MANUAL_CHECK_IN"
}

data class ReconciledDailyResult(
    val updatedSnapshot: DailySourceSnapshot,
    val dailyEntity: DailyTelemetryEntity,
    val usedFallbackAggregate: Boolean
)

/**
 * Pure-Kotlin idempotent telemetry reconciler.
 *
 * Invariants:
 * 1. Accessibility-assisted scroll signals NEVER increment `reelsDetected` (reserved strictly for
 *    genuinely verified detections / manual check-ins). They are tracked separately in
 *    `accessibilityEstimatedReels` and reflected in `reelsEstimated`.
 * 2. `INTERVAL_DAILY` aggregate fallback acts as a monotonic daily snapshot ceiling over
 *    `UsageEvents`-reconstructed seconds (`maxOf(eventSeconds, fallbackAggregateSeconds)`).
 * 3. `pendingSessionAccessibilityReels` and `pendingHourlyAccessibilityReels` ensure
 *    Accessibility signals + UsageEvents session estimates never double-stack daily or hourly.
 * 4. Automated daily confidence is strictly capped at <= 90% under `canRetrieveWindowContent = false`.
 */
object DailyTelemetryReconciler {

    fun computeDailyConfidencePercent(
        hasUsageEvents: Boolean,
        usedFallbackAggregate: Boolean,
        accessibilitySignalsCount: Int,
        meanSignalConfidence: Float,
        hasManualCheckIn: Boolean,
        hasAnyTelemetry: Boolean
    ): Int {
        if (!hasAnyTelemetry) return 0
        if (!hasUsageEvents && !usedFallbackAggregate && accessibilitySignalsCount <= 0 && hasManualCheckIn) {
            return 100
        }
        val safeMean = meanSignalConfidence.coerceIn(0f, 1f)
        return when {
            hasUsageEvents && accessibilitySignalsCount > 0 && !usedFallbackAggregate -> {
                (55 + (safeMean * 35f).roundToInt()).coerceIn(55, 90)
            }
            usedFallbackAggregate && accessibilitySignalsCount > 0 -> {
                (40 + (safeMean * 30f).roundToInt()).coerceIn(40, 70)
            }
            hasUsageEvents && !usedFallbackAggregate -> 55
            usedFallbackAggregate -> 35
            accessibilitySignalsCount > 0 -> {
                (safeMean * 45f).roundToInt().coerceIn(15, 45)
            }
            hasManualCheckIn -> 100
            else -> 0
        }
    }

    fun reconcileUsageAndFallback(
        currentSnapshot: DailySourceSnapshot,
        existingEntity: DailyTelemetryEntity?,
        eventDelta: DailyTelemetryDelta?,
        observedDailyAggregateSeconds: Int?,
        peakHour: Int,
        newCheckpointMillis: Long,
        nowMillis: Long,
        suppressedScrollEvents: Int = currentSnapshot.suppressedScrollEvents,
        meanSignalConfidence: Float = currentSnapshot.meanSignalConfidence
    ): ReconciledDailyResult {
        val dateKey = currentSnapshot.dateKey
        val baseEntity = existingEntity ?: TelemetryDateUtils.emptyDailyRow(dateKey)

        val nextEventFg = currentSnapshot.eventForegroundSeconds + (eventDelta?.instagramForegroundSeconds ?: 0)
        val nextEventEstSec = currentSnapshot.eventEstimatedReelSeconds + (eventDelta?.estimatedReelSeconds ?: 0)
        val nextEventReelsEst = currentSnapshot.eventReelsEstimated + (eventDelta?.reelsEstimated ?: 0)
        val addedSessions = eventDelta?.sessionsCount ?: 0

        // When UsageEvents closes a session, absorb pending in-session Accessibility estimates
        // into UsageEvents reconciliation so daily & hourly counts do not double-stack.
        val nextPendingAcc = if (addedSessions > 0) 0 else currentSnapshot.pendingSessionAccessibilityReels
        val nextPendingHourlyAcc = if (addedSessions > 0) {
            emptyMap()
        } else {
            currentSnapshot.pendingHourlyAccessibilityReels
        }

        val candidateAggregate = (observedDailyAggregateSeconds ?: 0).coerceAtLeast(0)
        val shouldApplyFallback = candidateAggregate >= 60 && candidateAggregate > nextEventFg
        val nextFallbackFg = if (shouldApplyFallback) {
            maxOf(currentSnapshot.fallbackAggregateSeconds, candidateAggregate)
        } else {
            currentSnapshot.fallbackAggregateSeconds
        }
        val fallbackIsActiveCeiling = nextFallbackFg > nextEventFg

        val authoritativeAutoFg = maxOf(nextEventFg, nextFallbackFg)
        val fallbackEstSec = UsageSessionReconstructor.estimateReelSeconds(nextFallbackFg)
        val fallbackEstReels = UsageSessionReconstructor.estimateReelCount(nextFallbackFg, fallbackEstSec)

        val authoritativeAutoEstSec = maxOf(nextEventEstSec, fallbackEstSec)
        val autoUsageReels = maxOf(nextEventReelsEst, fallbackEstReels)
        val reconciledEstimatedReels = maxOf(
            autoUsageReels + nextPendingAcc,
            currentSnapshot.accessibilityEstimatedReels
        )

        val totalFgSeconds = authoritativeAutoFg + currentSnapshot.manualForegroundSeconds
        val totalEstReelSeconds = (authoritativeAutoEstSec + currentSnapshot.manualEstimatedReelSeconds)
            .coerceIn(0, totalFgSeconds)

        val nextSessions = currentSnapshot.sessionsCount + addedSessions
        val nextLongest = maxOf(
            currentSnapshot.longestSessionSeconds,
            baseEntity.longestSessionSeconds,
            eventDelta?.longestSessionSeconds ?: 0
        )

        val nextSource = when {
            fallbackIsActiveCeiling && currentSnapshot.accessibilityEstimatedReels > 0 ->
                "${EstimateSource.USAGE_STATS_AGGREGATE}+${EstimateSource.ACCESSIBILITY_SIGNAL_ESTIMATE}"
            fallbackIsActiveCeiling -> EstimateSource.USAGE_STATS_AGGREGATE
            nextEventFg > 0 && currentSnapshot.accessibilityEstimatedReels > 0 ->
                EstimateSource.USAGE_EVENTS_WITH_ACCESSIBILITY
            nextEventFg > 0 -> EstimateSource.USAGE_EVENTS
            currentSnapshot.accessibilityEstimatedReels > 0 -> EstimateSource.ACCESSIBILITY_SIGNAL_ESTIMATE
            currentSnapshot.manualReels > 0 -> EstimateSource.MANUAL_CHECK_IN
            else -> currentSnapshot.lastEstimateSource
        }

        val nextTier = when {
            currentSnapshot.accessibilityEstimatedReels > 0 -> TelemetryAccuracyTier.SIGNAL_ASSISTED.name
            authoritativeAutoFg > 0 -> TelemetryAccuracyTier.USAGE_ESTIMATE.name
            currentSnapshot.manualReels > 0 -> TelemetryAccuracyTier.MANUAL_LOG.name
            else -> baseEntity.accuracyTier
        }

        val hasAnyTelemetry = totalFgSeconds > 0 ||
            totalEstReelSeconds > 0 ||
            reconciledEstimatedReels > 0 ||
            baseEntity.reelsDetected > 0

        val confidencePercent = computeDailyConfidencePercent(
            hasUsageEvents = nextEventFg > 0,
            usedFallbackAggregate = fallbackIsActiveCeiling,
            accessibilitySignalsCount = currentSnapshot.accessibilityEstimatedReels,
            meanSignalConfidence = meanSignalConfidence,
            hasManualCheckIn = currentSnapshot.manualReels > 0 || baseEntity.reelsDetected > 0,
            hasAnyTelemetry = hasAnyTelemetry
        )

        val resolvedPeakHour = if (peakHour >= 0) peakHour else baseEntity.peakHour
        val resolvedPeakLabel = if (resolvedPeakHour >= 0) {
            TelemetryDateUtils.formatPeakHourLabel(resolvedPeakHour)
        } else {
            "--"
        }

        val updatedSnapshot = currentSnapshot.copy(
            eventForegroundSeconds = nextEventFg,
            eventEstimatedReelSeconds = nextEventEstSec,
            eventReelsEstimated = nextEventReelsEst,
            fallbackAggregateSeconds = nextFallbackFg,
            pendingSessionAccessibilityReels = nextPendingAcc,
            pendingHourlyAccessibilityReels = nextPendingHourlyAcc,
            sessionsCount = nextSessions,
            longestSessionSeconds = nextLongest,
            suppressedScrollEvents = suppressedScrollEvents,
            meanSignalConfidence = meanSignalConfidence,
            detectionConfidencePercent = confidencePercent,
            lastEstimateSource = nextSource
        )

        val updatedEntity = baseEntity.copy(
            instagramForegroundSeconds = totalFgSeconds,
            estimatedReelSeconds = totalEstReelSeconds,
            // reelsDetected remains strictly for verified detections (plus manual check-ins), never Accessibility guesses.
            reelsDetected = baseEntity.reelsDetected,
            reelsEstimated = reconciledEstimatedReels,
            accuracyTier = nextTier,
            sessionsCount = nextSessions,
            longestSessionSeconds = nextLongest,
            peakHour = resolvedPeakHour,
            peakTimeLabel = resolvedPeakLabel,
            lastProcessedEventMillis = maxOf(baseEntity.lastProcessedEventMillis, newCheckpointMillis),
            accessibilityEstimatedReels = currentSnapshot.accessibilityEstimatedReels,
            detectionConfidencePercent = confidencePercent,
            suppressedScrollEvents = suppressedScrollEvents,
            syncState = SyncStatus.PENDING_UPLOAD.name,
            updatedAtMillis = nowMillis
        )

        return ReconciledDailyResult(
            updatedSnapshot = updatedSnapshot,
            dailyEntity = updatedEntity,
            usedFallbackAggregate = fallbackIsActiveCeiling
        )
    }

    fun applyAccessibilityEstimate(
        currentSnapshot: DailySourceSnapshot,
        existingEntity: DailyTelemetryEntity?,
        assistedEstimateIncrement: Int,
        currentHour: Int,
        nowMillis: Long,
        meanSignalConfidence: Float = 0.72f,
        suppressedScrollEvents: Int = currentSnapshot.suppressedScrollEvents
    ): ReconciledDailyResult {
        val dateKey = currentSnapshot.dateKey
        val baseEntity = existingEntity ?: TelemetryDateUtils.emptyDailyRow(dateKey)
        if (assistedEstimateIncrement <= 0) {
            val confidencePercent = computeDailyConfidencePercent(
                hasUsageEvents = currentSnapshot.eventForegroundSeconds > 0,
                usedFallbackAggregate = currentSnapshot.fallbackAggregateSeconds > currentSnapshot.eventForegroundSeconds,
                accessibilitySignalsCount = currentSnapshot.accessibilityEstimatedReels,
                meanSignalConfidence = meanSignalConfidence,
                hasManualCheckIn = currentSnapshot.manualReels > 0 || baseEntity.reelsDetected > 0,
                hasAnyTelemetry = baseEntity.instagramForegroundSeconds > 0 ||
                    baseEntity.reelsEstimated > 0 ||
                    baseEntity.reelsDetected > 0
            )
            val updatedSnap = currentSnapshot.copy(
                suppressedScrollEvents = suppressedScrollEvents,
                meanSignalConfidence = if (meanSignalConfidence > 0f) meanSignalConfidence else currentSnapshot.meanSignalConfidence,
                detectionConfidencePercent = confidencePercent
            )
            return ReconciledDailyResult(
                updatedSnapshot = updatedSnap,
                dailyEntity = baseEntity.copy(
                    suppressedScrollEvents = suppressedScrollEvents,
                    detectionConfidencePercent = confidencePercent
                ),
                usedFallbackAggregate = false
            )
        }

        val nextAccTotal = currentSnapshot.accessibilityEstimatedReels + assistedEstimateIncrement
        val nextPendingAcc = currentSnapshot.pendingSessionAccessibilityReels + assistedEstimateIncrement
        val updatedHourlyPending = currentSnapshot.pendingHourlyAccessibilityReels.toMutableMap().apply {
            this[currentHour] = (this[currentHour] ?: 0) + assistedEstimateIncrement
        }

        val fallbackEstSec = UsageSessionReconstructor.estimateReelSeconds(currentSnapshot.fallbackAggregateSeconds)
        val fallbackEstReels = UsageSessionReconstructor.estimateReelCount(
            currentSnapshot.fallbackAggregateSeconds,
            fallbackEstSec
        )
        val autoUsageReels = maxOf(currentSnapshot.eventReelsEstimated, fallbackEstReels)

        val reconciledEstimatedReels = maxOf(
            autoUsageReels + nextPendingAcc,
            nextAccTotal,
            baseEntity.reelsEstimated + assistedEstimateIncrement
        )

        val nextSource = if (currentSnapshot.eventForegroundSeconds > 0) {
            EstimateSource.USAGE_EVENTS_WITH_ACCESSIBILITY
        } else {
            EstimateSource.ACCESSIBILITY_SIGNAL_ESTIMATE
        }

        val confidencePercent = computeDailyConfidencePercent(
            hasUsageEvents = currentSnapshot.eventForegroundSeconds > 0,
            usedFallbackAggregate = currentSnapshot.fallbackAggregateSeconds > currentSnapshot.eventForegroundSeconds,
            accessibilitySignalsCount = nextAccTotal,
            meanSignalConfidence = meanSignalConfidence,
            hasManualCheckIn = currentSnapshot.manualReels > 0 || baseEntity.reelsDetected > 0,
            hasAnyTelemetry = true
        )

        val resolvedPeakHour = if (baseEntity.peakHour < 0) currentHour else baseEntity.peakHour
        val resolvedPeakLabel = if (baseEntity.peakHour < 0) {
            TelemetryDateUtils.formatPeakHourLabel(currentHour)
        } else {
            baseEntity.peakTimeLabel
        }

        val updatedSnapshot = currentSnapshot.copy(
            accessibilityEstimatedReels = nextAccTotal,
            pendingSessionAccessibilityReels = nextPendingAcc,
            pendingHourlyAccessibilityReels = updatedHourlyPending,
            suppressedScrollEvents = suppressedScrollEvents,
            meanSignalConfidence = meanSignalConfidence,
            detectionConfidencePercent = confidencePercent,
            lastEstimateSource = nextSource
        )

        val updatedEntity = baseEntity.copy(
            // CRITICAL: Accessibility-assisted estimates MUST NEVER increment reelsDetected.
            reelsDetected = baseEntity.reelsDetected,
            reelsEstimated = reconciledEstimatedReels,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            peakHour = resolvedPeakHour,
            peakTimeLabel = resolvedPeakLabel,
            accessibilityEstimatedReels = nextAccTotal,
            detectionConfidencePercent = confidencePercent,
            suppressedScrollEvents = suppressedScrollEvents,
            syncState = SyncStatus.PENDING_UPLOAD.name,
            updatedAtMillis = nowMillis
        )

        return ReconciledDailyResult(
            updatedSnapshot = updatedSnapshot,
            dailyEntity = updatedEntity,
            usedFallbackAggregate = false
        )
    }

    fun applyManualCheckIn(
        currentSnapshot: DailySourceSnapshot,
        addedSeconds: Int,
        addedReels: Int
    ): DailySourceSnapshot {
        val nextSessions = currentSnapshot.sessionsCount + 1
        val nextLongest = maxOf(currentSnapshot.longestSessionSeconds, addedSeconds)
        val nextManualReels = currentSnapshot.manualReels + addedReels
        val confidence = computeDailyConfidencePercent(
            hasUsageEvents = currentSnapshot.eventForegroundSeconds > 0,
            usedFallbackAggregate = currentSnapshot.fallbackAggregateSeconds > currentSnapshot.eventForegroundSeconds,
            accessibilitySignalsCount = currentSnapshot.accessibilityEstimatedReels,
            meanSignalConfidence = currentSnapshot.meanSignalConfidence,
            hasManualCheckIn = nextManualReels > 0,
            hasAnyTelemetry = true
        )
        return currentSnapshot.copy(
            manualForegroundSeconds = currentSnapshot.manualForegroundSeconds + addedSeconds,
            manualEstimatedReelSeconds = currentSnapshot.manualEstimatedReelSeconds + addedSeconds,
            manualReels = nextManualReels,
            sessionsCount = nextSessions,
            longestSessionSeconds = nextLongest,
            detectionConfidencePercent = confidence,
            lastEstimateSource = if (currentSnapshot.lastEstimateSource == EstimateSource.NONE) {
                EstimateSource.MANUAL_CHECK_IN
            } else {
                currentSnapshot.lastEstimateSource
            }
        )
    }
}
