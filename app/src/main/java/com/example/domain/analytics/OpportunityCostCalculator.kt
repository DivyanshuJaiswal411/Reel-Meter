package com.example.domain.analytics

import com.example.data.local.DailyTelemetryEntity
import com.example.data.telemetry.TrackingEngineState
import com.example.ui.viewmodel.OpportunityHorizon
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object OpportunityCostCalculator {

    const val HYPOTHETICAL_DISCLAIMER =
        "Hypothetical estimates based on estimated Reel time only — not total Instagram foreground time or guaranteed real-world accomplishments."

    fun calculate(
        horizon: OpportunityHorizon,
        today: DailyTelemetryEntity?,
        sevenDaySummary: AnalyticsSummary,
        trackingState: TrackingEngineState,
        assumptions: OpportunityCostAssumptions = OpportunityCostAssumptions(),
        variantIndex: Int = 0
    ): OpportunityCostResult {
        val norm = assumptions.normalized()

        // Strictly base calculations on estimatedReelSeconds — never instagramForegroundSeconds.
        val estReelSeconds: Int
        val foregroundSeconds: Int
        val activeDays: Int
        when (horizon) {
            OpportunityHorizon.TODAY -> {
                estReelSeconds = (today?.estimatedReelSeconds ?: 0).coerceAtLeast(0)
                foregroundSeconds = (today?.instagramForegroundSeconds ?: 0).coerceAtLeast(0)
                activeDays = if (estReelSeconds > 0 || foregroundSeconds > 0) 1 else 0
            }
            OpportunityHorizon.WEEK -> {
                estReelSeconds = sevenDaySummary.estimatedReelSeconds.coerceAtLeast(0)
                foregroundSeconds = sevenDaySummary.instagramForegroundSeconds.coerceAtLeast(0)
                activeDays = sevenDaySummary.recordedDaysCount
            }
        }

        val estReelMinutes = estReelSeconds / 60
        val foregroundMinutes = foregroundSeconds / 60
        val hasTelemetryData = estReelSeconds > 0 || foregroundSeconds > 0 || sevenDaySummary.hasData

        val coverageStatus = AnalyticsCalculator.resolveCoverageStatus(
            trackingState = trackingState,
            hasData = hasTelemetryData,
            recordedDaysCount = activeDays,
            expectedCalendarDays = if (horizon == OpportunityHorizon.TODAY) 1 else 7
        )

        val dwMinutes = (estReelMinutes * norm.deepWorkShare).roundToInt()
        val rdMinutes = (estReelMinutes * norm.readingShare).roundToInt()
        val vtMinutes = (estReelMinutes * norm.vitalityShare).roundToInt()
        val crMinutes = (estReelMinutes - dwMinutes - rdMinutes - vtMinutes).coerceAtLeast(0)

        val deepWorkBlocks = if (dwMinutes > 0) dwMinutes.toFloat() / norm.deepWorkBlockMinutes else 0f
        val pagesRead = if (rdMinutes > 0) (rdMinutes / norm.readingMinutesPerPage).roundToInt() else 0
        val vitalitySessions = if (vtMinutes > 0) vtMinutes.toFloat() / norm.vitalitySessionMinutes else 0f
        val craftSessions = if (crMinutes > 0) crMinutes.toFloat() / norm.craftSessionMinutes else 0f

        val v = variantIndex.mod(3)
        val equivalents = listOf(
            OpportunityEquivalentItem(
                id = "deep_work",
                category = "DEEP WORK",
                allocMinutes = dwMinutes,
                allocLabel = formatAllocMinutes(dwMinutes),
                shareFraction = norm.deepWorkShare,
                title = formatDeepWorkTitle(dwMinutes, deepWorkBlocks, norm.deepWorkBlockMinutes, v),
                description = "Hypothetical estimate at ${norm.deepWorkBlockMinutes} min per focused block (${(norm.deepWorkShare * 100).roundToInt()}% share of estimated Reel time).",
                progress = if (estReelSeconds > 0) norm.deepWorkShare.coerceIn(0.05f, 1f) else 0f
            ),
            OpportunityEquivalentItem(
                id = "reading",
                category = "KNOWLEDGE",
                allocMinutes = rdMinutes,
                allocLabel = formatAllocMinutes(rdMinutes),
                shareFraction = norm.readingShare,
                title = formatReadingTitle(rdMinutes, pagesRead, norm.readingMinutesPerPage, v),
                description = "Hypothetical estimate at ${formatRate(norm.readingMinutesPerPage)} min/page (${(norm.readingShare * 100).roundToInt()}% share of estimated Reel time).",
                progress = if (estReelSeconds > 0) norm.readingShare.coerceIn(0.05f, 1f) else 0f
            ),
            OpportunityEquivalentItem(
                id = "vitality",
                category = "VITALITY",
                allocMinutes = vtMinutes,
                allocLabel = formatAllocMinutes(vtMinutes),
                shareFraction = norm.vitalityShare,
                title = formatVitalityTitle(vtMinutes, vitalitySessions, norm.vitalitySessionMinutes, v),
                description = "Hypothetical estimate at ${norm.vitalitySessionMinutes} min per movement session (${(norm.vitalityShare * 100).roundToInt()}% share of estimated Reel time).",
                progress = if (estReelSeconds > 0) norm.vitalityShare.coerceIn(0.05f, 1f) else 0f
            ),
            OpportunityEquivalentItem(
                id = "craft",
                category = "CRAFT",
                allocMinutes = crMinutes,
                allocLabel = formatAllocMinutes(crMinutes),
                shareFraction = norm.craftShare,
                title = formatCraftTitle(crMinutes, craftSessions, norm.craftSessionMinutes, v),
                description = "Hypothetical estimate at ${norm.craftSessionMinutes} min per practice unit (${(norm.craftShare * 100).roundToInt()}% share of estimated Reel time).",
                progress = if (estReelSeconds > 0) norm.craftShare.coerceIn(0.05f, 1f) else 0f
            )
        )

        val avgDailyEstReelMinutes = when (horizon) {
            OpportunityHorizon.TODAY -> estReelMinutes
            OpportunityHorizon.WEEK -> if (activeDays > 0) (estReelMinutes.toFloat() / activeDays).roundToInt() else 0
        }

        val effectivePivotMin = if (avgDailyEstReelMinutes > 0) {
            minOf(norm.dailyPivotMinutes, avgDailyEstReelMinutes)
        } else {
            0
        }
        val weeklyYieldHours = (effectivePivotMin * 7) / 60f
        val annualReclaimHours = (effectivePivotMin * 365) / 60f
        val annualSolarDays = annualReclaimHours / 24f

        return OpportunityCostResult(
            horizon = horizon,
            estimatedReelSeconds = estReelSeconds,
            estimatedReelMinutes = estReelMinutes,
            instagramForegroundSeconds = foregroundSeconds,
            instagramForegroundMinutes = foregroundMinutes,
            activeDaysCount = activeDays,
            hasTelemetryData = hasTelemetryData,
            coverageStatus = coverageStatus,
            normalizedAssumptions = norm,
            equivalents = equivalents,
            effectiveDailyPivotMinutes = effectivePivotMin,
            weeklyYieldHours = weeklyYieldHours,
            annualReclaimHours = annualReclaimHours,
            annualSolarDays = annualSolarDays,
            disclaimer = HYPOTHETICAL_DISCLAIMER
        )
    }

    private fun formatDeepWorkTitle(
        allocMin: Int,
        blocks: Float,
        blockMinutes: Int,
        variant: Int
    ): String {
        if (allocMin <= 0) return "0 ${blockMinutes}-min focus blocks (no estimated Reel time)"
        val countStr = formatCount(blocks)
        return when (variant) {
            1 -> "$countStr ${blockMinutes}-min design or writing sprints (est.)"
            2 -> "$countStr ${blockMinutes}-min uninterrupted coding blocks (est.)"
            else -> "$countStr ${blockMinutes}-min deep work blocks (est.)"
        }
    }

    private fun formatReadingTitle(
        allocMin: Int,
        pages: Int,
        minutesPerPage: Float,
        variant: Int
    ): String {
        if (allocMin <= 0) return "0 pages (no estimated Reel time)"
        val chapters = (allocMin / 25f)
        return when (variant) {
            1 -> "~$pages pages of long-form reading (est.)"
            2 -> "~${formatCount(chapters)} technical chapters (${allocMin}m est.)"
            else -> "~$pages pages at ${formatRate(minutesPerPage)}m/page (est.)"
        }
    }

    private fun formatVitalityTitle(
        allocMin: Int,
        sessions: Float,
        sessionMinutes: Int,
        variant: Int
    ): String {
        if (allocMin <= 0) return "0 movement sessions (no estimated Reel time)"
        val walkKm = (allocMin / 12f)
        return when (variant) {
            1 -> "~${formatCount(sessions)} mobility or yoga routines (est.)"
            2 -> "~${String.format(Locale.US, "%.1f", walkKm)} km outdoor walk pace (est.)"
            else -> "~${formatCount(sessions)} ${sessionMinutes}-min training sessions (est.)"
        }
    }

    private fun formatCraftTitle(
        allocMin: Int,
        sessions: Float,
        sessionMinutes: Int,
        variant: Int
    ): String {
        if (allocMin <= 0) return "0 practice units (no estimated Reel time)"
        val countStr = formatCount(sessions)
        return when (variant) {
            1 -> "~$countStr meal-prep or studio blocks (est.)"
            2 -> "~$countStr ${sessionMinutes}-min instrument or sketch drills (est.)"
            else -> "~$countStr ${sessionMinutes}-min skill practice units (est.)"
        }
    }

    private fun formatAllocMinutes(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m alloc." else "${m}m alloc."
    }

    private fun formatCount(value: Float): String {
        return if (value >= 2f || abs(value - value.roundToInt()) < 0.08f) {
            value.roundToInt().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    private fun formatRate(rate: Float): String {
        return if (abs(rate - rate.roundToInt()) < 0.05f) {
            rate.roundToInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rate)
        }
    }
}
