package com.example.domain.analytics

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.effectiveReelCount
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.TrackingEngineState
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

object InsightEngine {

    private const val MIN_MEANINGFUL_FOREGROUND_DELTA_SEC = 300 // 5 minutes
    private const val MIN_MEANINGFUL_REEL_DELTA_SEC = 300 // 5 minutes
    private const val MIN_MEANINGFUL_PERCENT_CHANGE = 5f

    fun generate(
        sevenDaySummary: AnalyticsSummary,
        weekComparison: WeekOverWeekComparison,
        allDailyRows: List<DailyTelemetryEntity>,
        trackingState: TrackingEngineState,
        preferences: UserPreferences,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): InsightsReport {
        val todayKey = AnalyticsCalculator.dateKeyFromMillis(nowMillis, timeZone)
        val nonFutureDaily = allDailyRows
            .filter { it.dateKey.isNotBlank() && it.dateKey <= todayKey }
            .sortedBy { it.dateKey }

        val coverageWarning = buildCoverageWarning(
            sevenDaySummary = sevenDaySummary,
            trackingState = trackingState
        )

        val consecutiveRecordedDays = computeConsecutiveRecordedDays(
            nonFutureDaily = nonFutureDaily,
            todayKey = todayKey,
            timeZone = timeZone
        )

        val complianceDays = sevenDaySummary.dailySeries.map { day ->
            val active = hasActivity(day)
            DayComplianceStatus(
                dateKey = day.dateKey,
                shortLetter = day.shortDay,
                hasTelemetry = active,
                withinQuota = active && day.effectiveReelCount() <= preferences.dailyReelQuota
            )
        }
        val withinQuotaCount = complianceDays.count { it.withinQuota }

        val circadianBars = buildCircadianBars(sevenDaySummary)

        val statusSummaryLabel = when {
            !trackingState.isInstagramInstalled && !sevenDaySummary.hasData ->
                "ON-DEVICE TELEMETRY • INSTAGRAM NOT FOUND"
            !trackingState.usageAccessGranted && !sevenDaySummary.hasData ->
                "ON-DEVICE TELEMETRY • ACCESS REQUIRED"
            trackingState.isTrackingPaused ->
                "ON-DEVICE TELEMETRY • PAUSED"
            sevenDaySummary.hasData ->
                "ON-DEVICE TELEMETRY • ${sevenDaySummary.recordedDaysCount}/7 ACTIVE DAYS"
            else ->
                "ON-DEVICE TELEMETRY • AWAITING DATA"
        }

        if (!sevenDaySummary.hasData) {
            return InsightsReport(
                statusSummaryLabel = statusSummaryLabel,
                isDataSufficient = false,
                coverageWarning = coverageWarning,
                insights = emptyList(),
                circadianBars = circadianBars,
                eveningSharePercent = null,
                peakWindowLabel = "--",
                weeklyQuotaComplianceDays = complianceDays,
                withinQuotaDaysCount = 0,
                recordedDaysCount = 0,
                consecutiveRecordedDays = 0,
                quickSessionsCount = 0,
                mediumSessionsCount = 0,
                deepSessionsCount = 0,
                totalSessionsCount = 0,
                longestSessionMinutes = 0,
                longestSessionDayLabel = "--"
            )
        }

        val generated = mutableListOf<GeneratedInsight>()

        // 1. Tracking coverage / data-quality notice when partial or permission-limited
        if (coverageWarning != null) {
            generated.add(
                GeneratedInsight(
                    id = "coverage_notice",
                    category = InsightCategory.COVERAGE,
                    badge = "DATA COVERAGE",
                    headline = coverageWarning.title,
                    observation = coverageWarning.message,
                    recommendation = coverageWarning.actionHint,
                    metricLabel = "${sevenDaySummary.recordedDaysCount}/${sevenDaySummary.expectedCalendarDays} days",
                    subLabel = sevenDaySummary.coverageStatus.label,
                    isEstimatedMetric = false
                )
            )
        }

        // 2. Peak hour / circadian window (ONLY when reliable hourly telemetry exists)
        if (sevenDaySummary.hasReliableHourlyData && sevenDaySummary.peakHour != null) {
            val peakLabel = sevenDaySummary.peakWindowLabel
            val eveningPct = sevenDaySummary.eveningSharePercent ?: 0
            val sleepGuardHour = TelemetryDateUtils.formatPeakHourLabel(preferences.sleepGuardStartHour)
            generated.add(
                GeneratedInsight(
                    id = "circadian_peak_window",
                    category = InsightCategory.CIRCADIAN,
                    badge = "PEAK WINDOW",
                    headline = "Most activity occurred around $peakLabel.",
                    observation = if (eveningPct > 0) {
                        "$eveningPct% of recorded Instagram activity in this window happened between 8:00 PM and midnight, with peak volume in the $peakLabel hour."
                    } else {
                        "Your highest hourly Instagram activity in the last 7 days occurred between $peakLabel."
                    },
                    recommendation = if (eveningPct >= 30 && !preferences.sleepGuardEnabled) {
                        "Consider enabling Sleep-Guard Wind-Down before $sleepGuardHour to add a gentle boundary around evening scrolling."
                    } else if (preferences.sleepGuardEnabled) {
                        "Sleep-Guard Wind-Down is active starting at $sleepGuardHour to support your evening routine."
                    } else {
                        "Most of your activity stayed earlier in the day, leaving late evening hours clear."
                    },
                    metricLabel = peakLabel,
                    subLabel = if (eveningPct > 0) "$eveningPct% Evening Share" else "Hourly Telemetry",
                    isEstimatedMetric = false
                )
            )
        }

        // 3. Usage increase or decrease vs previous equivalent period
        if (weekComparison.hasCurrentData && weekComparison.hasEquivalentPreviousData) {
            val fgDeltaSec = weekComparison.foregroundDeltaSeconds
            val fgPct = weekComparison.foregroundPercentageChange
            val isMeaningful = abs(fgDeltaSec) >= MIN_MEANINGFUL_FOREGROUND_DELTA_SEC ||
                (fgPct != null && abs(fgPct) >= MIN_MEANINGFUL_PERCENT_CHANGE)

            if (isMeaningful) {
                val directionWord = if (fgDeltaSec >= 0) "higher" else "lower"
                val deltaText = AnalyticsCalculator.formatDurationSeconds(abs(fgDeltaSec))
                val pctLabel = fgPct?.let {
                    val sign = if (it >= 0f) "+" else ""
                    String.format(Locale.US, "%s%.0f%%", sign, it)
                } ?: "+$deltaText"

                val partialNote = if (weekComparison.isCurrentWeekIncomplete) {
                    "Comparing the first ${weekComparison.currentDaysElapsed} days of this week against the same ${weekComparison.currentDaysElapsed} days last week."
                } else {
                    "Comparing this 7-day calendar week against the previous 7-day week."
                }

                val maxCompareSec = maxOf(
                    weekComparison.currentForegroundSeconds,
                    weekComparison.previousEquivalentForegroundSeconds,
                    1
                ).toFloat()

                generated.add(
                    GeneratedInsight(
                        id = "usage_trend_wow",
                        category = InsightCategory.HABITS,
                        badge = "USAGE TREND",
                        headline = "Instagram time is $deltaText $directionWord than the prior equivalent period.",
                        observation = "$partialNote Current total is ${AnalyticsCalculator.formatDurationSeconds(weekComparison.currentForegroundSeconds)} vs ${AnalyticsCalculator.formatDurationSeconds(weekComparison.previousEquivalentForegroundSeconds)} previously.",
                        recommendation = if (fgDeltaSec > 0) {
                            "Review which sessions expanded your total and decide whether a shorter daily check-in fits your week."
                        } else {
                            "Notice what routines helped keep Instagram foreground time lower during this stretch."
                        },
                        metricLabel = pctLabel,
                        subLabel = weekComparison.comparisonPeriodLabel,
                        isEstimatedMetric = false,
                        progressRows = listOf(
                            InsightProgressMetric(
                                label = if (weekComparison.isCurrentWeekIncomplete) {
                                    "This week (${weekComparison.currentDaysElapsed}d so far)"
                                } else {
                                    "This week (7d)"
                                },
                                valueLabel = AnalyticsCalculator.formatDurationSeconds(weekComparison.currentForegroundSeconds),
                                progress = (weekComparison.currentForegroundSeconds / maxCompareSec).coerceIn(0.05f, 1f),
                                isHighlighted = fgDeltaSec > 0
                            ),
                            InsightProgressMetric(
                                label = "Prior equivalent (${weekComparison.currentDaysElapsed}d)",
                                valueLabel = AnalyticsCalculator.formatDurationSeconds(weekComparison.previousEquivalentForegroundSeconds),
                                progress = (weekComparison.previousEquivalentForegroundSeconds / maxCompareSec).coerceIn(0.05f, 1f),
                                isHighlighted = false
                            )
                        )
                    )
                )
            }
        }

        // 4. Meaningful change in estimated Reel time (strictly labeled as estimated)
        if (weekComparison.hasCurrentData && weekComparison.hasEquivalentPreviousData) {
            val estDeltaSec = weekComparison.estimatedReelDeltaSeconds
            val estPct = weekComparison.estimatedReelPercentageChange
            val isSignificantEstChange = abs(estDeltaSec) >= MIN_MEANINGFUL_REEL_DELTA_SEC &&
                (estPct == null || abs(estPct) >= 10f)

            if (isSignificantEstChange) {
                val estDirection = if (estDeltaSec >= 0) "increased" else "decreased"
                val estDeltaFormatted = AnalyticsCalculator.formatDurationSeconds(abs(estDeltaSec))
                val metric = estPct?.let {
                    val sign = if (it >= 0f) "+" else ""
                    String.format(Locale.US, "%s%.0f%% Est.", sign, it)
                } ?: "$estDeltaFormatted Est."

                generated.add(
                    GeneratedInsight(
                        id = "estimated_reel_time_change",
                        category = InsightCategory.HABITS,
                        badge = "EST. REEL TIME",
                        headline = "Estimated Reel time $estDirection by $estDeltaFormatted.",
                        observation = "Based on your session estimates, Reel exposure moved from ${AnalyticsCalculator.formatDurationSeconds(weekComparison.previousEquivalentEstimatedReelSeconds)} to ${AnalyticsCalculator.formatDurationSeconds(weekComparison.currentEstimatedReelSeconds)} across ${weekComparison.currentDaysElapsed} equivalent days.",
                        recommendation = if (estDeltaSec > 0 && !preferences.softFrictionEnabled) {
                            "Turning on a ${preferences.breathingDelaySeconds.toInt()}-second Soft Friction pause can create a brief check-in before starting a Reel session."
                        } else {
                            "Keep tracking with Usage Access enabled to refine your estimated Reel exposure over time."
                        },
                        metricLabel = metric,
                        subLabel = "Estimated Reel exposure",
                        isEstimatedMetric = true
                    )
                )
            }
        }

        // 5. Highest-usage day (requires at least 2 recorded days to be a meaningful comparison)
        val peakDay = sevenDaySummary.peakDay
        if (peakDay != null && sevenDaySummary.recordedDaysCount >= 2) {
            val peakFg = AnalyticsCalculator.formatDurationSeconds(peakDay.instagramForegroundSeconds)
            val peakEstReel = AnalyticsCalculator.formatDurationSeconds(peakDay.estimatedReelSeconds)
            generated.add(
                GeneratedInsight(
                    id = "highest_usage_day",
                    category = InsightCategory.HABITS,
                    badge = "PEAK DAY",
                    headline = "${peakDay.fullDayName} recorded your highest Instagram usage ($peakFg).",
                    observation = "On ${peakDay.dateLabel}, Instagram foreground time reached $peakFg, with an estimated $peakEstReel of Reel time across ${peakDay.sessionsCount} recorded sessions.",
                    recommendation = "Check whether specific times of day on ${peakDay.fullDayName} tend to trigger longer scroll stretches.",
                    metricLabel = peakFg,
                    subLabel = peakDay.dateLabel,
                    isEstimatedMetric = false
                )
            )
        }

        // 6. Consecutive days & quota consistency
        if (sevenDaySummary.recordedDaysCount >= 1) {
            val headline = if (consecutiveRecordedDays >= 2) {
                "$consecutiveRecordedDays consecutive days of telemetry recorded."
            } else {
                "$withinQuotaCount of ${sevenDaySummary.recordedDaysCount} active days stayed within your quota."
            }
            val observation = buildString {
                append("Over the last 7 calendar days, activity was recorded on ${sevenDaySummary.recordedDaysCount} day")
                if (sevenDaySummary.recordedDaysCount != 1) append("s")
                append(", and $withinQuotaCount stayed at or below your ${preferences.dailyReelQuota}-reel daily target.")
                if (consecutiveRecordedDays >= 2) {
                    append(" Your current continuous telemetry streak is $consecutiveRecordedDays days.")
                }
            }
            val recommendation = if (withinQuotaCount == sevenDaySummary.recordedDaysCount) {
                "Your current daily target fits your recent pace well."
            } else {
                "If your daily target feels too tight or too loose, you can adjust it anytime in Profile."
            }
            generated.add(
                GeneratedInsight(
                    id = "consistency_and_quota",
                    category = InsightCategory.WINS,
                    badge = "CONSISTENCY",
                    headline = headline,
                    observation = observation,
                    recommendation = recommendation,
                    metricLabel = "$withinQuotaCount/${sevenDaySummary.recordedDaysCount} Within Quota",
                    subLabel = if (consecutiveRecordedDays >= 2) "$consecutiveRecordedDays-day streak" else "7-day log",
                    isEstimatedMetric = false
                )
            )
        }

        val isSufficient = sevenDaySummary.recordedDaysCount >= 2

        return InsightsReport(
            statusSummaryLabel = statusSummaryLabel,
            isDataSufficient = isSufficient,
            coverageWarning = coverageWarning,
            insights = generated,
            circadianBars = circadianBars,
            eveningSharePercent = sevenDaySummary.eveningSharePercent,
            peakWindowLabel = sevenDaySummary.peakWindowLabel,
            weeklyQuotaComplianceDays = complianceDays,
            withinQuotaDaysCount = withinQuotaCount,
            recordedDaysCount = sevenDaySummary.recordedDaysCount,
            consecutiveRecordedDays = consecutiveRecordedDays,
            quickSessionsCount = sevenDaySummary.sessionDistribution.quickCount,
            mediumSessionsCount = sevenDaySummary.sessionDistribution.mediumCount,
            deepSessionsCount = sevenDaySummary.sessionDistribution.deepCount,
            totalSessionsCount = sevenDaySummary.sessionsCount,
            longestSessionMinutes = sevenDaySummary.longestSessionMinutes,
            longestSessionDayLabel = sevenDaySummary.longestSessionDayLabel
        )
    }

    private fun buildCoverageWarning(
        sevenDaySummary: AnalyticsSummary,
        trackingState: TrackingEngineState
    ): TelemetryCoverageWarning? {
        return when {
            !trackingState.isInstagramInstalled && !sevenDaySummary.hasData -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.INSTAGRAM_NOT_INSTALLED,
                title = "Instagram is not installed on this device",
                message = "ReelMeter did not detect com.instagram.android, so no foreground sessions have been recorded.",
                actionHint = "Install Instagram or keep previously synced telemetry if signed in."
            )
            !trackingState.usageAccessGranted && !sevenDaySummary.hasData -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.PERMISSION_REQUIRED,
                title = "Usage Access permission is required",
                message = "Without Usage Access, ReelMeter cannot read foreground Instagram sessions or build behavioral insights.",
                actionHint = "Grant Usage Access in Onboarding or Profile to start telemetry tracking."
            )
            trackingState.isTrackingPaused -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.TRACKING_PAUSED,
                title = "Telemetry tracking is currently paused",
                message = if (sevenDaySummary.hasData) {
                    "Insights below reflect previously recorded data only. New sessions are not being collected while paused."
                } else {
                    "No insights are available while tracking is paused and no prior sessions exist."
                },
                actionHint = "Resume tracking when you are ready to continue collecting local telemetry."
            )
            !sevenDaySummary.hasData -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.EMPTY,
                title = "Not enough telemetry yet",
                message = "No Instagram foreground activity has been recorded in the last 7 days.",
                actionHint = "Use Instagram normally or tap Sync Telemetry after a session to populate insights."
            )
            sevenDaySummary.recordedDaysCount < 2 -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.PARTIAL,
                title = "Limited tracking coverage (${sevenDaySummary.recordedDaysCount} day recorded)",
                message = "Multi-day trends and peak-day comparisons unlock automatically once at least 2 days of telemetry are recorded.",
                actionHint = if (!trackingState.usageAccessGranted) {
                    "Re-enable Usage Access to capture ongoing daily sessions."
                } else null
            )
            !trackingState.usageAccessGranted -> TelemetryCoverageWarning(
                status = TelemetryCoverageStatus.PARTIAL,
                title = "Usage Access is currently off",
                message = "Showing insights from previously stored sessions. New Instagram activity will not be captured until access is restored.",
                actionHint = "Restore Usage Access in Profile -> Permissions."
            )
            else -> null
        }
    }

    private fun computeConsecutiveRecordedDays(
        nonFutureDaily: List<DailyTelemetryEntity>,
        todayKey: String,
        timeZone: TimeZone
    ): Int {
        val activeKeys = nonFutureDaily
            .filter { hasActivity(it) }
            .map { it.dateKey }
            .toSet()
        if (activeKeys.isEmpty()) return 0

        // Start from today if active today, otherwise from yesterday if active yesterday
        val yesterdayKey = AnalyticsCalculator.dateKeyPlusDays(todayKey, -1, timeZone)
        var cursorKey = when {
            todayKey in activeKeys -> todayKey
            yesterdayKey in activeKeys -> yesterdayKey
            else -> return 0
        }

        var streak = 0
        var guard = 0
        while (cursorKey in activeKeys && guard < 365) {
            streak++
            cursorKey = AnalyticsCalculator.dateKeyPlusDays(cursorKey, -1, timeZone)
            guard++
        }
        return streak
    }

    private fun buildCircadianBars(summary: AnalyticsSummary): List<CircadianBarPoint> {
        if (!summary.hasReliableHourlyData) return emptyList()
        // Group 24 hours into 12 two-hour blocks (00:00..22:00) for clean visual bars
        val hourly = summary.hourlyAggregate
        val blocks = (0 until 24 step 2).map { startHour ->
            val h1 = hourly.getOrNull(startHour)
            val h2 = hourly.getOrNull(startHour + 1)
            val fgSec = (h1?.instagramForegroundSeconds ?: 0) + (h2?.instagramForegroundSeconds ?: 0)
            val reels = (h1?.effectiveReelCount() ?: 0) + (h2?.effectiveReelCount() ?: 0)
            Triple(startHour, fgSec, reels)
        }
        val maxMetric = blocks.maxOfOrNull { (_, fg, reels) ->
            if (fg > 0) fg else reels * 60
        }?.coerceAtLeast(1) ?: 1

        val peakStartHour = blocks.maxByOrNull { (_, fg, reels) ->
            if (fg > 0) fg else reels * 60
        }?.first

        return blocks.map { (hour, fg, reels) ->
            val raw = if (fg > 0) fg else reels * 60
            val height = if (raw <= 0) 0.1f else (raw.toFloat() / maxMetric.toFloat()).coerceIn(0.18f, 1f)
            CircadianBarPoint(
                hour = hour,
                label = "${hour.toString().padStart(2, '0')}:00",
                foregroundSeconds = fg,
                reelsCount = reels,
                normalizedHeight = height,
                isPeak = hour == peakStartHour && raw > 0
            )
        }
    }

    private fun hasActivity(row: DailyTelemetryEntity): Boolean {
        return row.instagramForegroundSeconds > 0 ||
            row.estimatedReelSeconds > 0 ||
            row.reelsDetected > 0 ||
            row.reelsEstimated > 0
    }
}
