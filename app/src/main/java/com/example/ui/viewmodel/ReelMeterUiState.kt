package com.example.ui.viewmodel

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.durationMinutes
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.estimatedReelMinutes
import com.example.data.local.resolvedAccuracyTier
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import kotlin.math.roundToInt

enum class AnalyticsRange(val label: String, val daySpan: Int?) {
    TODAY("Today", 1),
    SEVEN_DAYS("7 Days", 7),
    THIRTY_DAYS("30 Days", 30),
    ALL_TIME("All Time", null)
}

enum class InsightFilter(val label: String) {
    ALL("All Insights"),
    CIRCADIAN("Circadian"),
    HABITS("Habits"),
    WINS("Wins")
}

enum class OpportunityHorizon {
    TODAY,
    WEEK
}

enum class ThresholdPreviewTier(
    val key: String,
    val tierIndex: Int,
    val emoji: String,
    val defaultSampleCount: Int,
    val subtitle: String
) {
    LOW("low", 0, "😊", 20, "Healthy equilibrium"),
    MODERATE("moderate", 1, "😐", 55, "Ambient awareness"),
    HIGH("high", 2, "😵", 115, "Cognitive friction warning"),
    URGENT("urgent", 3, "🥵", 180, "Intervention suggested");

    fun sampleCountFor(thresholds: com.example.data.preferences.EmojiThresholds): Int {
        return when (this) {
            LOW -> (thresholds.lowMax / 2).coerceAtLeast(1)
            MODERATE -> ((thresholds.lowMax + thresholds.moderateMax) / 2)
            HIGH -> ((thresholds.moderateMax + thresholds.highMax) / 2)
            URGENT -> thresholds.highMax + 25
        }
    }
}

data class OpportunityEquivalent(
    val category: String,
    val allocLabel: String,
    val title: String,
    val description: String,
    val progress: Float
)

data class ReelMeterUiState(
    val hasLoadedPrefs: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val trackingState: TrackingEngineState = TrackingEngineState(),
    val todayDateKey: String = TelemetryDateUtils.todayDateKey(),
    val today: DailyTelemetryEntity? = null,
    val weekly: List<DailyTelemetryEntity> = emptyList(),
    val previousWeek: List<DailyTelemetryEntity> = emptyList(),
    val allDaily: List<DailyTelemetryEntity> = emptyList(),
    val hourly: List<HourlyUsageEntity> = emptyList(),
    val sessions: List<ScrollSessionEntity> = emptyList(),
    val selectedAnalyticsRange: AnalyticsRange = AnalyticsRange.SEVEN_DAYS,
    val selectedChartDayIndex: Int = 6,
    val selectedInsightFilter: InsightFilter = InsightFilter.ALL,
    val selectedHorizon: OpportunityHorizon = OpportunityHorizon.TODAY,
    val equivalentVariantIndex: Int = 0,
    val selectedPreviewTier: ThresholdPreviewTier = ThresholdPreviewTier.MODERATE,
    val isSyncing: Boolean = false,
    val lastSyncLabel: String = "Not synced",
    val statusBannerMessage: String? = null
) {
    val todayReels: Int get() = today?.effectiveReelCount() ?: 0
    val todayReelsDetected: Int get() = today?.reelsDetected ?: 0
    val todayReelsEstimated: Int get() = today?.reelsEstimated ?: 0
    val todayMinutes: Int get() = today?.effectiveInstagramMinutes() ?: 0
    val todayEstimatedReelMinutes: Int get() = today?.estimatedReelMinutes() ?: 0
    val todaySessions: Int get() = today?.sessionsCount ?: 0
    val todayLongestSessionMin: Int get() = ((today?.longestSessionSeconds ?: 0) / 60)
    val todayPeakTime: String get() = today?.peakTimeLabel?.takeIf { it.isNotBlank() } ?: "--"

    val todayAccuracyTier: TelemetryAccuracyTier
        get() = when {
            today != null -> today.resolvedAccuracyTier()
            permissions.accessibilityEnabled && permissions.usageAccessGranted -> TelemetryAccuracyTier.SIGNAL_ASSISTED
            permissions.usageAccessGranted -> TelemetryAccuracyTier.USAGE_ESTIMATE
            else -> TelemetryAccuracyTier.UNAVAILABLE
        }

    val trackingStatus: TrackingStatus
        get() = ReelTrackingEngine.resolveTrackingStatus(
            isInstagramInstalled = trackingState.isInstagramInstalled,
            isTrackingPaused = preferences.trackingPaused || trackingState.isTrackingPaused,
            usageAccessGranted = permissions.usageAccessGranted,
            accessibilityEnabled = permissions.accessibilityEnabled,
            usedFallbackAggregate = trackingState.usedFallbackAggregate
        )

    val quotaProgress: Float
        get() = (todayReels.toFloat() / preferences.dailyReelQuota.coerceAtLeast(1)).coerceIn(0f, 1.5f)

    val quotaPercentInt: Int
        get() = ((todayReels.toFloat() / preferences.dailyReelQuota.coerceAtLeast(1)) * 100).toInt()

    val currentStatusEmoji: String
        get() = preferences.emojiThresholds.emojiFor(todayReels)

    val currentStatusLabel: String
        get() = preferences.emojiThresholds.labelFor(todayReels)

    val weeklyTotalReels: Int get() = weekly.sumOf { it.effectiveReelCount() }
    val weeklyTotalMinutes: Int get() = weekly.sumOf { it.effectiveInstagramMinutes() }
    val weeklyActiveDaysCount: Int get() = weekly.count { it.instagramForegroundSeconds > 0 || it.effectiveReelCount() > 0 }
    val dailyAvgMinutes: Int
        get() {
            val active = weekly.filter { it.instagramForegroundSeconds > 0 || it.effectiveReelCount() > 0 }
            return if (active.isNotEmpty()) active.map { it.effectiveInstagramMinutes() }.average().roundToInt() else 0
        }

    val yesterdayRow: DailyTelemetryEntity?
        get() = if (weekly.size >= 2) weekly[weekly.size - 2] else null

    val todayVsYesterdayPercent: Int?
        get() {
            val prev = yesterdayRow?.effectiveReelCount() ?: 0
            if (prev <= 0) return null
            return (((todayReels - prev).toFloat() / prev) * 100f).roundToInt()
        }

    val weeklyPeakDay: DailyTelemetryEntity?
        get() = weekly.maxByOrNull { it.effectiveReelCount() }?.takeIf { it.effectiveReelCount() > 0 || it.instagramForegroundSeconds > 0 }

    val weeklyPeakWindowLabel: String
        get() {
            val bestHour = hourly.maxByOrNull { it.effectiveReelCount() + (it.instagramForegroundSeconds / 60) }
            if (bestHour == null || (bestHour.effectiveReelCount() == 0 && bestHour.instagramForegroundSeconds == 0)) {
                return "--"
            }
            val start = TelemetryDateUtils.formatPeakHourLabel(bestHour.hour)
            val endHour = (bestHour.hour + 1) % 24
            val end = TelemetryDateUtils.formatPeakHourLabel(endHour)
            return "$start – $end"
        }

    val avgSessionMinutes: Float
        get() {
            if (sessions.isEmpty()) return 0f
            return sessions.map { it.instagramForegroundSeconds / 60f }.average().toFloat()
        }

    val rangeDailyRows: List<DailyTelemetryEntity>
        get() = when (selectedAnalyticsRange) {
            AnalyticsRange.TODAY -> listOfNotNull(today ?: TelemetryDateUtils.emptyDailyRow(todayDateKey))
            AnalyticsRange.SEVEN_DAYS -> weekly
            AnalyticsRange.THIRTY_DAYS -> {
                val cutoff = TelemetryDateUtils.dayStartMillis(TelemetryDateUtils.dateKeyDaysAgo(29))
                allDaily.filter { it.dayEpochMillis >= cutoff }
            }
            AnalyticsRange.ALL_TIME -> allDaily
        }

    val rangeTotalReels: Int
        get() = rangeDailyRows.sumOf { it.effectiveReelCount() }

    val rangeTotalMinutes: Int
        get() = rangeDailyRows.sumOf { it.effectiveInstagramMinutes() }

    val rangeDailyAvgMinutes: Int
        get() {
            val active = rangeDailyRows.filter { it.instagramForegroundSeconds > 0 || it.effectiveReelCount() > 0 }
            return if (active.isNotEmpty()) active.map { it.effectiveInstagramMinutes() }.average().roundToInt() else 0
        }

    val rangePeakDay: DailyTelemetryEntity?
        get() = rangeDailyRows.maxByOrNull { it.effectiveReelCount() }
            ?.takeIf { it.effectiveReelCount() > 0 || it.instagramForegroundSeconds > 0 }

    val previousWeekTotalReels: Int get() = previousWeek.sumOf { it.effectiveReelCount() }
    val previousWeekTotalMinutes: Int get() = previousWeek.sumOf { it.effectiveInstagramMinutes() }
    val hasPreviousWeekData: Boolean
        get() = previousWeek.any { it.effectiveReelCount() > 0 || it.instagramForegroundSeconds > 0 }

    val bedtimeHourlyPercent: Int?
        get() {
            val total = hourly.sumOf { it.effectiveReelCount() }
            if (total <= 0) return null
            val late = hourly.filter { it.hour in 20..23 }.sumOf { it.effectiveReelCount() }
            return ((late.toFloat() / total) * 100f).roundToInt()
        }

    val safeBoundaryStreakDays: Int
        get() {
            val quota = preferences.dailyReelQuota
            var streak = 0
            for (day in weekly.reversed()) {
                val hasActivity = day.instagramForegroundSeconds > 0 || day.effectiveReelCount() > 0
                if (hasActivity && day.effectiveReelCount() <= quota) {
                    streak++
                } else {
                    break
                }
            }
            return streak
        }

    val sessionDistributionCounts: Triple<Int, Int, Int>
        get() {
            if (sessions.isEmpty()) return Triple(0, 0, 0)
            val quick = sessions.count { it.durationMinutes() < 2 }
            val medium = sessions.count { it.durationMinutes() in 2..15 }
            val deep = sessions.count { it.durationMinutes() > 15 }
            return Triple(quick, medium, deep)
        }
}
