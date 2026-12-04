package com.example.data.telemetry

import com.example.data.local.ScrollSessionEntity

enum class UsageSignalType {
    INSTAGRAM_FOREGROUND,
    INSTAGRAM_BACKGROUND,
    INSTAGRAM_STOPPED,
    OTHER_APP_FOREGROUND,
    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    DEVICE_SHUTDOWN
}

data class RawUsageSignal(
    val packageName: String,
    val className: String? = null,
    val signalType: UsageSignalType,
    val timestampMillis: Long
)

enum class TrackingStatus(val label: String) {
    USAGE_BASED("Usage-Based Tracking"),
    ACCESSIBILITY_ASSISTED_ESTIMATE("Accessibility-Assisted Estimate"),
    ESTIMATED("Estimated"),
    PERMISSION_UNAVAILABLE("Permission Unavailable"),
    INSTAGRAM_NOT_INSTALLED("Instagram Not Installed"),
    TRACKING_PAUSED("Tracking Paused")
}

data class ReconstructedInterval(
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val endedBy: String
) {
    val durationMillis: Long
        get() = (endTimeMillis - startTimeMillis).coerceAtLeast(0L)
}

data class DailyTelemetryDelta(
    val dateKey: String,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsEstimated: Int,
    val sessionsCount: Int,
    val longestSessionSeconds: Int
)

data class HourlyTelemetryDelta(
    val dateKey: String,
    val hour: Int,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsEstimated: Int
)

data class UsageReconstructionResult(
    val intervals: List<ReconstructedInterval>,
    val sessions: List<ScrollSessionEntity>,
    val dailyDeltas: List<DailyTelemetryDelta>,
    val hourlyDeltas: List<HourlyTelemetryDelta>,
    val totalInstagramForegroundSeconds: Int,
    val totalEstimatedReelSeconds: Int,
    val totalReelsEstimated: Int,
    val newCheckpointMillis: Long,
    val openSessionStartMillis: Long,
    val isInstagramCurrentlyForeground: Boolean,
    val processedEventCount: Int,
    val skippedDuplicateOrStaleCount: Int
)

enum class WindowScrollContext(val label: String) {
    UNKNOWN("Unknown Context"),
    FULLSCREEN_FEED_OR_REEL_CANDIDATE("Main Fullscreen Candidate"),
    NON_REEL_OVERLAY_OR_DIALOG("Non-Reel Overlay / Dialog")
}

enum class ConfidenceBand(val label: String) {
    UNAVAILABLE("Unavailable"),
    LOW("Low Estimate"),
    MEDIUM("Moderate Estimate"),
    HIGH_ESTIMATE("Signal-Assisted Estimate"),
    MANUAL("Manual Check-In");

    companion object {
        fun fromPercent(percent: Int, isManualOnly: Boolean = false): ConfidenceBand {
            if (isManualOnly) return MANUAL
            return when {
                percent <= 0 -> UNAVAILABLE
                percent < 45 -> LOW
                percent < 70 -> MEDIUM
                else -> HIGH_ESTIMATE
            }
        }
    }
}

data class WindowStateSignal(
    val timestampMillis: Long,
    val className: String? = null,
    val isFullScreen: Boolean = true,
    val windowId: Int = -1
)

data class ScrollSignalSample(
    val timestampMillis: Long,
    val className: String? = null,
    val isFullScreen: Boolean = true,
    val windowId: Int = -1,
    val fromIndex: Int = -1,
    val toIndex: Int = -1,
    val itemCount: Int = -1,
    val scrollX: Int = -1,
    val scrollY: Int = -1,
    val scrollDeltaX: Int = -1,
    val scrollDeltaY: Int = -1,
    val maxScrollY: Int = -1
)

enum class ScrollSignalDecision {
    SIGNAL_ACCEPTED_ASSISTED,
    AWAITING_PACED_CADENCE,
    IGNORED_TRACKING_PAUSED,
    IGNORED_NO_FOREGROUND_SESSION,
    IGNORED_SCREEN_NON_INTERACTIVE,
    IGNORED_COOLDOWN_DEBOUNCED,
    IGNORED_OUT_OF_ORDER_TIMESTAMP,
    IGNORED_DUPLICATE_EVENT,
    IGNORED_HORIZONTAL_SCROLL,
    IGNORED_OVERLAY_CONTEXT
}

data class TrackingEngineState(
    val trackingStatus: TrackingStatus = TrackingStatus.PERMISSION_UNAVAILABLE,
    val isInstagramInstalled: Boolean = true,
    val usageAccessGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val isTrackingPaused: Boolean = false,
    val isInstagramInForeground: Boolean = false,
    val activeSessionStartMillis: Long = 0L,
    val lastProcessedEventMillis: Long = 0L,
    val lastSyncTimestampMillis: Long = 0L,
    val rawScrollSignalsObserved: Int = 0,
    val suppressedScrollSignalsObserved: Int = 0,
    val accessibilityEstimatedReelsToday: Int = 0,
    val dailyConfidencePercent: Int = 0,
    val dailyEstimateSource: String = EstimateSource.NONE,
    val activeWindowContext: WindowScrollContext = WindowScrollContext.UNKNOWN,
    val lastScrollDecision: ScrollSignalDecision? = null,
    val usedFallbackAggregate: Boolean = false,
    val lastError: String? = null
)

data class TelemetrySyncOutcome(
    val trackingStatus: TrackingStatus,
    val syncedFromSystem: Boolean,
    val reconstructedSessionsCount: Int,
    val instagramForegroundMinutesToday: Int,
    val estimatedReelsToday: Int,
    val usedFallbackAggregate: Boolean = false,
    val message: String
)
