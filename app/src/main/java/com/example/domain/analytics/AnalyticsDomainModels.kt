package com.example.domain.analytics

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.OpportunityHorizon

enum class TelemetryCoverageStatus(val label: String) {
    COMPLETE("Full window coverage"),
    PARTIAL("Partial coverage"),
    EMPTY("No telemetry recorded"),
    PERMISSION_REQUIRED("Usage access required"),
    TRACKING_PAUSED("Tracking paused"),
    INSTAGRAM_NOT_INSTALLED("Instagram not installed")
}

data class AnalyticsDateWindow(
    val range: AnalyticsRange,
    val startDateKey: String,
    val endDateKey: String,
    val todayDateKey: String,
    val dateKeys: List<String>,
    val expectedCalendarDays: Int,
    val isCurrentDayIncluded: Boolean,
    val isCurrentDayIncomplete: Boolean
)

data class SessionDistribution(
    val quickCount: Int = 0,
    val mediumCount: Int = 0,
    val deepCount: Int = 0
) {
    val total: Int get() = quickCount + mediumCount + deepCount
    val quickPercent: Int get() = if (total == 0) 0 else ((quickCount.toFloat() / total) * 100f).toInt()
    val mediumPercent: Int get() = if (total == 0) 0 else ((mediumCount.toFloat() / total) * 100f).toInt()
    val deepPercent: Int get() = if (total == 0) 0 else (100 - quickPercent - mediumPercent).coerceAtLeast(0)
}

data class AnalyticsSummary(
    val range: AnalyticsRange,
    val window: AnalyticsDateWindow,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val verifiedReelsDetected: Int,
    val reelsEstimated: Int,
    val effectiveReelCount: Int,
    val recordedDaysCount: Int,
    val expectedCalendarDays: Int,
    val dailyAvgForegroundSeconds: Int,
    val dailyAvgEstimatedReelSeconds: Int,
    val dailyAvgReels: Int,
    val dailySeries: List<DailyTelemetryEntity>,
    val hourlyAggregate: List<HourlyUsageEntity>,
    val sessions: List<ScrollSessionEntity>,
    val sessionsCount: Int,
    val avgSessionMinutes: Float,
    val longestSessionSeconds: Int,
    val longestSessionDayLabel: String,
    val peakDay: DailyTelemetryEntity?,
    val peakHour: Int?,
    val peakWindowLabel: String,
    val eveningSharePercent: Int?,
    val sessionDistribution: SessionDistribution,
    val hasData: Boolean,
    val hasReliableHourlyData: Boolean,
    val accuracyTier: TelemetryAccuracyTier,
    val coverageStatus: TelemetryCoverageStatus,
    val averageConfidencePercent: Int = 0
) {
    val instagramForegroundMinutes: Int get() = instagramForegroundSeconds / 60
    val estimatedReelMinutes: Int get() = estimatedReelSeconds / 60
    val dailyAvgForegroundMinutes: Int get() = dailyAvgForegroundSeconds / 60
    val dailyAvgEstimatedReelMinutes: Int get() = dailyAvgEstimatedReelSeconds / 60
    val longestSessionMinutes: Int get() = longestSessionSeconds / 60
}

data class WeekOverWeekComparison(
    val currentPeriodStartKey: String,
    val currentPeriodEndKey: String,
    val previousEquivalentStartKey: String,
    val previousEquivalentEndKey: String,
    val previousFullWeekStartKey: String,
    val previousFullWeekEndKey: String,
    val currentDaysElapsed: Int,
    val isCurrentWeekIncomplete: Boolean,
    val currentForegroundSeconds: Int,
    val previousEquivalentForegroundSeconds: Int,
    val previousFullWeekForegroundSeconds: Int,
    val currentEstimatedReelSeconds: Int,
    val previousEquivalentEstimatedReelSeconds: Int,
    val previousFullWeekEstimatedReelSeconds: Int,
    val currentReelsCount: Int,
    val previousEquivalentReelsCount: Int,
    val previousFullWeekReelsCount: Int,
    val foregroundDeltaSeconds: Int,
    val estimatedReelDeltaSeconds: Int,
    val reelsDeltaCount: Int,
    val foregroundPercentageChange: Float?,
    val estimatedReelPercentageChange: Float?,
    val reelsPercentageChange: Float?,
    val hasCurrentData: Boolean,
    val hasEquivalentPreviousData: Boolean,
    val hasFullPreviousWeekData: Boolean,
    val currentActiveDays: Int,
    val previousEquivalentActiveDays: Int,
    val comparisonPeriodLabel: String
) {
    val currentForegroundMinutes: Int get() = currentForegroundSeconds / 60
    val previousEquivalentForegroundMinutes: Int get() = previousEquivalentForegroundSeconds / 60
    val previousFullWeekForegroundMinutes: Int get() = previousFullWeekForegroundSeconds / 60
    val currentEstimatedReelMinutes: Int get() = currentEstimatedReelSeconds / 60
    val previousEquivalentEstimatedReelMinutes: Int get() = previousEquivalentEstimatedReelSeconds / 60
    val foregroundDeltaMinutes: Int get() = foregroundDeltaSeconds / 60
    val estimatedReelDeltaMinutes: Int get() = estimatedReelDeltaSeconds / 60
    val isForegroundPercentageDefined: Boolean get() = foregroundPercentageChange != null
    val isReelsPercentageDefined: Boolean get() = reelsPercentageChange != null
    val isEstimatedReelPercentageDefined: Boolean get() = estimatedReelPercentageChange != null

    val currentShareOfEquivalentComparison: Float
        get() {
            val total = currentForegroundSeconds + previousEquivalentForegroundSeconds
            return if (total <= 0) 0f else (currentForegroundSeconds.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val previousShareOfEquivalentComparison: Float
        get() {
            val total = currentForegroundSeconds + previousEquivalentForegroundSeconds
            return if (total <= 0) 0f else (previousEquivalentForegroundSeconds.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

enum class InsightCategory(val label: String) {
    CIRCADIAN("Circadian"),
    HABITS("Habits"),
    WINS("Wins"),
    COVERAGE("Data Quality")
}

data class InsightProgressMetric(
    val label: String,
    val valueLabel: String,
    val progress: Float,
    val isHighlighted: Boolean = false
)

data class GeneratedInsight(
    val id: String,
    val category: InsightCategory,
    val badge: String,
    val headline: String,
    val observation: String,
    val recommendation: String?,
    val metricLabel: String,
    val subLabel: String? = null,
    val isEstimatedMetric: Boolean = false,
    val progressRows: List<InsightProgressMetric> = emptyList()
)

data class TelemetryCoverageWarning(
    val status: TelemetryCoverageStatus,
    val title: String,
    val message: String,
    val actionHint: String? = null
)

data class DayComplianceStatus(
    val dateKey: String,
    val shortLetter: String,
    val hasTelemetry: Boolean,
    val withinQuota: Boolean
)

data class CircadianBarPoint(
    val hour: Int,
    val label: String,
    val foregroundSeconds: Int,
    val reelsCount: Int,
    val normalizedHeight: Float,
    val isPeak: Boolean
)

data class InsightsReport(
    val statusSummaryLabel: String,
    val isDataSufficient: Boolean,
    val coverageWarning: TelemetryCoverageWarning?,
    val insights: List<GeneratedInsight>,
    val circadianBars: List<CircadianBarPoint>,
    val eveningSharePercent: Int?,
    val peakWindowLabel: String,
    val weeklyQuotaComplianceDays: List<DayComplianceStatus>,
    val withinQuotaDaysCount: Int,
    val recordedDaysCount: Int,
    val consecutiveRecordedDays: Int,
    val quickSessionsCount: Int,
    val mediumSessionsCount: Int,
    val deepSessionsCount: Int,
    val totalSessionsCount: Int,
    val longestSessionMinutes: Int,
    val longestSessionDayLabel: String
)

data class OpportunityCostAssumptions(
    val deepWorkBlockMinutes: Int = 45,
    val readingMinutesPerPage: Float = 1.0f,
    val vitalitySessionMinutes: Int = 40,
    val craftSessionMinutes: Int = 20,
    val deepWorkShare: Float = 0.45f,
    val readingShare: Float = 0.25f,
    val vitalityShare: Float = 0.20f,
    val craftShare: Float = 0.10f,
    val dailyPivotMinutes: Int = 45
) {
    fun normalized(): OpportunityCostAssumptions {
        val dw = deepWorkShare.coerceAtLeast(0f)
        val rd = readingShare.coerceAtLeast(0f)
        val vt = vitalityShare.coerceAtLeast(0f)
        val cr = craftShare.coerceAtLeast(0f)
        val sum = dw + rd + vt + cr
        val (nDw, nRd, nVt, nCr) = if (sum > 0.0001f) {
            listOf(dw / sum, rd / sum, vt / sum, cr / sum)
        } else {
            listOf(0.45f, 0.25f, 0.20f, 0.10f)
        }
        return copy(
            deepWorkBlockMinutes = deepWorkBlockMinutes.coerceAtLeast(5),
            readingMinutesPerPage = readingMinutesPerPage.coerceAtLeast(0.25f),
            vitalitySessionMinutes = vitalitySessionMinutes.coerceAtLeast(5),
            craftSessionMinutes = craftSessionMinutes.coerceAtLeast(5),
            deepWorkShare = nDw,
            readingShare = nRd,
            vitalityShare = nVt,
            craftShare = nCr,
            dailyPivotMinutes = dailyPivotMinutes.coerceAtLeast(5)
        )
    }
}

data class OpportunityEquivalentItem(
    val id: String,
    val category: String,
    val allocMinutes: Int,
    val allocLabel: String,
    val shareFraction: Float,
    val title: String,
    val description: String,
    val progress: Float
)

data class OpportunityCostResult(
    val horizon: OpportunityHorizon,
    val estimatedReelSeconds: Int,
    val estimatedReelMinutes: Int,
    val instagramForegroundSeconds: Int,
    val instagramForegroundMinutes: Int,
    val activeDaysCount: Int,
    val hasTelemetryData: Boolean,
    val coverageStatus: TelemetryCoverageStatus,
    val normalizedAssumptions: OpportunityCostAssumptions,
    val equivalents: List<OpportunityEquivalentItem>,
    val effectiveDailyPivotMinutes: Int,
    val weeklyYieldHours: Float,
    val annualReclaimHours: Float,
    val annualSolarDays: Float,
    val disclaimer: String
)
