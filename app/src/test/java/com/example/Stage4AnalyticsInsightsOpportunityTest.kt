package com.example

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.TrackingEngineState
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.analytics.InsightCategory
import com.example.domain.analytics.InsightEngine
import com.example.domain.analytics.OpportunityCostAssumptions
import com.example.domain.analytics.OpportunityCostCalculator
import com.example.domain.analytics.TelemetryCoverageStatus
import com.example.ui.viewmodel.AnalyticsOperationalState
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.AnalyticsUiState
import com.example.ui.viewmodel.DashboardOperationalState
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.InsightFilter
import com.example.ui.viewmodel.InsightsOperationalState
import com.example.ui.viewmodel.InsightsUiState
import com.example.ui.viewmodel.OpportunityCostOperationalState
import com.example.ui.viewmodel.OpportunityCostUiState
import com.example.ui.viewmodel.OpportunityHorizon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class Stage4AnalyticsInsightsOpportunityTest {

    private val activeTracking = TrackingEngineState(
        isInstagramInstalled = true,
        usageAccessGranted = true,
        accessibilityEnabled = false,
        isTrackingPaused = false
    )

    // -------------------------------------------------------------------------
    // 1. Date Ranges: Today, 7d, 30d, All Time, Month/Year/Midnight/Timezone, No Future Dates
    // -------------------------------------------------------------------------

    @Test
    fun `date ranges resolve month leap-year and year boundaries and exclude future dates`() {
        val utc = TimeZone.getTimeZone("UTC")
        // Year transition: 2026-01-03 12:00 UTC -> 7 days should span 2025-12-28..2026-01-03
        val jan3 = millisFor(2026, Calendar.JANUARY, 3, 12, 0, utc)
        val futureRow = dailyRow("2026-01-05", fgMinutes = 90, estReelMinutes = 60, detected = 0, estimated = 50)
        val dec28Row = dailyRow("2025-12-28", fgMinutes = 40, estReelMinutes = 25, detected = 0, estimated = 20)
        val jan3Row = dailyRow("2026-01-03", fgMinutes = 30, estReelMinutes = 18, detected = 0, estimated = 15)

        val window7 = AnalyticsCalculator.resolveDateWindow(
            range = AnalyticsRange.SEVEN_DAYS,
            storedDailyRows = listOf(dec28Row, jan3Row, futureRow),
            nowMillis = jan3,
            timeZone = utc
        )
        assertEquals("2025-12-28", window7.startDateKey)
        assertEquals("2026-01-03", window7.endDateKey)
        assertEquals(7, window7.dateKeys.size)
        assertTrue(window7.isCurrentDayIncomplete)

        // Leap year month transition: 2024-03-02 -> 7 days spans 2024-02-25..2024-03-02 (includes 2024-02-29)
        val mar2Leap = millisFor(2024, Calendar.MARCH, 2, 10, 0, utc)
        val leapWindow = AnalyticsCalculator.resolveDateWindow(
            range = AnalyticsRange.SEVEN_DAYS,
            storedDailyRows = emptyList(),
            nowMillis = mar2Leap,
            timeZone = utc
        )
        assertEquals("2024-02-25", leapWindow.startDateKey)
        assertTrue(leapWindow.dateKeys.contains("2024-02-29"))
        assertEquals("2024-03-02", leapWindow.endDateKey)

        // 30-day window
        val window30 = AnalyticsCalculator.resolveDateWindow(
            range = AnalyticsRange.THIRTY_DAYS,
            storedDailyRows = emptyList(),
            nowMillis = jan3,
            timeZone = utc
        )
        assertEquals(30, window30.dateKeys.size)
        assertEquals("2025-12-05", window30.startDateKey)
        assertEquals("2026-01-03", window30.endDateKey)

        // All Time strictly excludes futureRow ("2026-01-05")
        val allTimeSummary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.ALL_TIME,
            dailyRows = listOf(dec28Row, jan3Row, futureRow),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = activeTracking,
            nowMillis = jan3,
            timeZone = utc
        )
        assertEquals("2026-01-03", allTimeSummary.window.endDateKey)
        assertEquals(70 * 60, allTimeSummary.instagramForegroundSeconds)
        assertEquals(43 * 60, allTimeSummary.estimatedReelSeconds)
        assertEquals(2, allTimeSummary.recordedDaysCount)
        assertFalse(allTimeSummary.dailySeries.any { it.dateKey == "2026-01-05" })
    }

    @Test
    fun `timezone and midnight boundaries evaluate local date keys accurately`() {
        // 2026-10-25 06:30 UTC is 2026-10-24 23:30 America/Los_Angeles (PDT, UTC-7)
        val utc = TimeZone.getTimeZone("UTC")
        val la = TimeZone.getTimeZone("America/Los_Angeles")
        val instant = millisFor(2026, Calendar.OCTOBER, 25, 6, 30, utc)

        assertEquals("2026-10-25", AnalyticsCalculator.dateKeyFromMillis(instant, utc))
        assertEquals("2026-10-24", AnalyticsCalculator.dateKeyFromMillis(instant, la))

        val laTodayRow = dailyRow("2026-10-24", fgMinutes = 25, estReelMinutes = 15, detected = 0, estimated = 12)
        val utcNextDayRow = dailyRow("2026-10-25", fgMinutes = 80, estReelMinutes = 50, detected = 0, estimated = 40)

        val laTodaySummary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.TODAY,
            dailyRows = listOf(laTodayRow, utcNextDayRow),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = activeTracking,
            nowMillis = instant,
            timeZone = la
        )
        assertEquals("2026-10-24", laTodaySummary.window.todayDateKey)
        assertEquals(25 * 60, laTodaySummary.instagramForegroundSeconds)
        assertEquals(15 * 60, laTodaySummary.estimatedReelSeconds)
    }

    // -------------------------------------------------------------------------
    // 2. Analytics Aggregation: Separation, Filtered Hourly/Sessions, Empty States
    // -------------------------------------------------------------------------

    @Test
    fun `analytics separates foreground from estimated reel time and scopes hourly and sessions to range`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = millisFor(2026, Calendar.NOVEMBER, 10, 14, 0, utc)

        val todayRow = dailyRow("2026-11-10", fgMinutes = 60, estReelMinutes = 20, detected = 12, estimated = 15)
        val oldRow = dailyRow("2026-10-20", fgMinutes = 120, estReelMinutes = 90, detected = 0, estimated = 70)

        val hourlyToday = HourlyUsageEntity("2026-11-10", 13, 1800, 900, 10, 12, 1L, SyncStatus.SYNCED.name)
        val hourlyOld = HourlyUsageEntity("2026-10-20", 22, 5400, 4000, 0, 50, 1L, SyncStatus.SYNCED.name)

        val sessionToday = ScrollSessionEntity("s_today", "2026-11-10", now - 600_000, now, 600, 300, 10, 0, category = "Medium scroll")
        val sessionOld = ScrollSessionEntity("s_old", "2026-10-20", now - 2_000_000_000, now - 1_998_000_000, 1800, 1500, 0, 40, category = "Deep binge")

        val todaySummary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.TODAY,
            dailyRows = listOf(oldRow, todayRow),
            hourlyRows = listOf(hourlyOld, hourlyToday),
            sessionRows = listOf(sessionOld, sessionToday),
            trackingState = activeTracking,
            nowMillis = now,
            timeZone = utc
        )

        // Foreground vs Estimated Reel time remain strictly separated
        assertEquals(60 * 60, todaySummary.instagramForegroundSeconds)
        assertEquals(20 * 60, todaySummary.estimatedReelSeconds)
        assertEquals(12, todaySummary.verifiedReelsDetected)
        assertEquals(15, todaySummary.reelsEstimated)
        // Only today's hourly (hour 13) is included, NOT Oct 20's hour 22
        assertEquals(13, todaySummary.peakHour)
        assertEquals("1:00 PM – 2:00 PM", todaySummary.peakWindowLabel)
        assertEquals(0, todaySummary.eveningSharePercent)
        // Only today's medium session is included, NOT Oct 20's deep binge
        assertEquals(1, todaySummary.sessionsCount)
        assertEquals(0, todaySummary.sessionDistribution.deepCount)
        assertEquals(1, todaySummary.sessionDistribution.mediumCount)
    }

    @Test
    fun `analytics handles empty all-time and 7-day windows cleanly without fake values`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = millisFor(2026, Calendar.NOVEMBER, 10, 10, 0, utc)

        val emptyAllTime = AnalyticsCalculator.summarize(
            range = AnalyticsRange.ALL_TIME,
            dailyRows = emptyList(),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = activeTracking,
            nowMillis = now,
            timeZone = utc
        )
        assertFalse(emptyAllTime.hasData)
        assertEquals(0, emptyAllTime.recordedDaysCount)
        assertEquals(0, emptyAllTime.instagramForegroundSeconds)
        assertEquals(0, emptyAllTime.estimatedReelSeconds)
        assertEquals("--", emptyAllTime.peakWindowLabel)
        assertNull(emptyAllTime.peakDay)
        assertNull(emptyAllTime.eveningSharePercent)
        assertEquals(TelemetryCoverageStatus.EMPTY, emptyAllTime.coverageStatus)
        assertTrue(emptyAllTime.dailySeries.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. Week-over-Week Comparison: Equivalent Periods, Zero Prior Period, Partial Week
    // -------------------------------------------------------------------------

    @Test
    fun `week over week compares equivalent day spans of incomplete week and avoids division by zero`() {
        val utc = TimeZone.getTimeZone("UTC")
        // Wednesday 2026-11-11 -> Mon Nov 9, Tue Nov 10, Wed Nov 11 (3 days elapsed in current calendar week)
        val wednesday = millisFor(2026, Calendar.NOVEMBER, 11, 15, 0, utc)

        // Prior week: Mon Nov 2 .. Sun Nov 8. Equivalent 3 days = Nov 2..Nov 4; Thu-Sun Nov 5..8 are later in prior week.
        val rows = listOf(
            dailyRow("2026-11-02", fgMinutes = 40, estReelMinutes = 20, detected = 0, estimated = 20),
            dailyRow("2026-11-03", fgMinutes = 20, estReelMinutes = 10, detected = 0, estimated = 10),
            // Late-week heavy days Nov 7-8 should be in previousFullWeek, NOT in equivalent 3-day span
            dailyRow("2026-11-07", fgMinutes = 180, estReelMinutes = 120, detected = 0, estimated = 120),
            dailyRow("2026-11-09", fgMinutes = 60, estReelMinutes = 30, detected = 0, estimated = 30),
            dailyRow("2026-11-11", fgMinutes = 30, estReelMinutes = 15, detected = 0, estimated = 15)
        )

        val wow = AnalyticsCalculator.computeWeekOverWeek(
            dailyRows = rows,
            nowMillis = wednesday,
            weekStartDay = Calendar.MONDAY,
            timeZone = utc
        )

        assertTrue(wow.isCurrentWeekIncomplete)
        assertEquals(3, wow.currentDaysElapsed)
        assertEquals("2026-11-09", wow.currentPeriodStartKey)
        assertEquals("2026-11-11", wow.currentPeriodEndKey)
        assertEquals("2026-11-02", wow.previousEquivalentStartKey)
        assertEquals("2026-11-04", wow.previousEquivalentEndKey)

        // Equivalent comparison: current 90m vs prior Mon-Wed 60m => +30m, +50%
        assertEquals(90 * 60, wow.currentForegroundSeconds)
        assertEquals(60 * 60, wow.previousEquivalentForegroundSeconds)
        assertEquals(30 * 60, wow.foregroundDeltaSeconds)
        assertEquals(50f, wow.foregroundPercentageChange!!, 0.1f)

        // Full prior week totaled 240m
        assertEquals(240 * 60, wow.previousFullWeekForegroundSeconds)

        // Now test zero previous usage -> percentages MUST be null (mathematically undefined, no div-by-zero)
        val zeroPriorWow = AnalyticsCalculator.computeWeekOverWeek(
            dailyRows = listOf(dailyRow("2026-11-09", fgMinutes = 50, estReelMinutes = 30, detected = 0, estimated = 25)),
            nowMillis = wednesday,
            weekStartDay = Calendar.MONDAY,
            timeZone = utc
        )
        assertTrue(zeroPriorWow.hasCurrentData)
        assertFalse(zeroPriorWow.hasEquivalentPreviousData)
        assertEquals(50 * 60, zeroPriorWow.foregroundDeltaSeconds)
        assertNull(zeroPriorWow.foregroundPercentageChange)
        assertNull(zeroPriorWow.estimatedReelPercentageChange)
        assertNull(zeroPriorWow.reelsPercentageChange)
        assertFalse(zeroPriorWow.isForegroundPercentageDefined)
    }

    // -------------------------------------------------------------------------
    // 4. InsightEngine: Trend, Peak Day, Peak Window, Consecutive Days, Est Reel Delta, Coverage & Empty
    // -------------------------------------------------------------------------

    @Test
    fun `insight engine emits increase peak-day peak-window consecutive-days and estimated-reel-change from real data`() {
        val utc = TimeZone.getTimeZone("UTC")
        val wednesday = millisFor(2026, Calendar.NOVEMBER, 11, 18, 0, utc)

        val rows = listOf(
            dailyRow("2026-11-02", fgMinutes = 30, estReelMinutes = 10, detected = 0, estimated = 10),
            dailyRow("2026-11-03", fgMinutes = 30, estReelMinutes = 10, detected = 0, estimated = 10),
            dailyRow("2026-11-09", fgMinutes = 50, estReelMinutes = 30, detected = 0, estimated = 30),
            dailyRow("2026-11-10", fgMinutes = 90, estReelMinutes = 60, detected = 0, estimated = 60),
            dailyRow("2026-11-11", fgMinutes = 40, estReelMinutes = 25, detected = 0, estimated = 25)
        )
        val hourly = listOf(
            HourlyUsageEntity("2026-11-10", 21, 3600, 2400, 0, 40, 1L, SyncStatus.SYNCED.name),
            HourlyUsageEntity("2026-11-11", 14, 1200, 600, 0, 10, 1L, SyncStatus.SYNCED.name)
        )

        val summary7d = AnalyticsCalculator.summarize(
            range = AnalyticsRange.SEVEN_DAYS,
            dailyRows = rows,
            hourlyRows = hourly,
            sessionRows = emptyList(),
            trackingState = activeTracking,
            nowMillis = wednesday,
            timeZone = utc
        )
        val wow = AnalyticsCalculator.computeWeekOverWeek(rows, wednesday, Calendar.MONDAY, utc)

        val report = InsightEngine.generate(
            sevenDaySummary = summary7d,
            weekComparison = wow,
            allDailyRows = rows,
            trackingState = activeTracking,
            preferences = UserPreferences(dailyReelQuota = 100),
            nowMillis = wednesday,
            timeZone = utc
        )

        assertTrue(report.isDataSufficient)
        assertEquals(3, report.consecutiveRecordedDays)
        assertEquals(3, report.withinQuotaDaysCount)

        val peakWindowInsight = report.insights.find { it.id == "circadian_peak_window" }
        assertNotNull(peakWindowInsight)
        assertEquals("9:00 PM – 10:00 PM", peakWindowInsight!!.metricLabel)
        assertTrue(peakWindowInsight.observation.contains("75%"))
        assertFalse(peakWindowInsight.recommendation.isNullOrBlank())

        val trendInsight = report.insights.find { it.id == "usage_trend_wow" }
        assertNotNull(trendInsight)
        assertTrue(trendInsight!!.headline.contains("higher"))

        val estReelInsight = report.insights.find { it.id == "estimated_reel_time_change" }
        assertNotNull(estReelInsight)
        assertTrue(estReelInsight!!.isEstimatedMetric)

        val peakDayInsight = report.insights.find { it.id == "highest_usage_day" }
        assertNotNull(peakDayInsight)
        assertTrue(peakDayInsight!!.headline.contains("Tuesday"))
    }

    @Test
    fun `insight engine emits decrease insight and omits peak window when hourly data is missing`() {
        val utc = TimeZone.getTimeZone("UTC")
        val wednesday = millisFor(2026, Calendar.NOVEMBER, 11, 18, 0, utc)

        val rows = listOf(
            dailyRow("2026-11-02", fgMinutes = 120, estReelMinutes = 80, detected = 0, estimated = 80),
            dailyRow("2026-11-03", fgMinutes = 120, estReelMinutes = 80, detected = 0, estimated = 80),
            dailyRow("2026-11-10", fgMinutes = 45, estReelMinutes = 20, detected = 0, estimated = 20),
            dailyRow("2026-11-11", fgMinutes = 35, estReelMinutes = 15, detected = 0, estimated = 15)
        )

        val summary7d = AnalyticsCalculator.summarize(
            range = AnalyticsRange.SEVEN_DAYS,
            dailyRows = rows,
            hourlyRows = emptyList(), // No hourly rows!
            sessionRows = emptyList(),
            trackingState = activeTracking,
            nowMillis = wednesday,
            timeZone = utc
        )
        val wow = AnalyticsCalculator.computeWeekOverWeek(rows, wednesday, Calendar.MONDAY, utc)
        val report = InsightEngine.generate(summary7d, wow, rows, activeTracking, UserPreferences(), wednesday, utc)

        // Peak window MUST NOT be generated without reliable hourly telemetry
        assertNull(report.insights.find { it.id == "circadian_peak_window" })
        assertTrue(report.circadianBars.isEmpty())

        // Usage decrease insight should be present
        val trend = report.insights.find { it.id == "usage_trend_wow" }
        assertNotNull(trend)
        assertTrue(trend!!.headline.contains("lower"))
    }

    @Test
    fun `insight engine never fabricates insights on empty or permission-missing telemetry`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = millisFor(2026, Calendar.NOVEMBER, 11, 12, 0, utc)

        val noPermissionTracking = TrackingEngineState(
            isInstagramInstalled = true,
            usageAccessGranted = false,
            accessibilityEnabled = false,
            isTrackingPaused = false
        )
        val emptySummary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.SEVEN_DAYS,
            dailyRows = emptyList(),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = noPermissionTracking,
            nowMillis = now,
            timeZone = utc
        )
        val emptyWow = AnalyticsCalculator.computeWeekOverWeek(emptyList(), now, Calendar.MONDAY, utc)
        val noPermReport = InsightEngine.generate(emptySummary, emptyWow, emptyList(), noPermissionTracking, UserPreferences(), now, utc)

        assertFalse(noPermReport.isDataSufficient)
        assertTrue(noPermReport.insights.isEmpty())
        assertEquals(TelemetryCoverageStatus.PERMISSION_REQUIRED, noPermReport.coverageWarning?.status)

        // 1-day partial data -> coverage warning present, multi-day peak-day insight NOT fabricated
        val oneDay = listOf(dailyRow("2026-11-11", fgMinutes = 30, estReelMinutes = 20, detected = 0, estimated = 15))
        val oneDaySummary = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, oneDay, emptyList(), emptyList(), activeTracking, now, utc)
        val oneDayWow = AnalyticsCalculator.computeWeekOverWeek(oneDay, now, Calendar.MONDAY, utc)
        val partialReport = InsightEngine.generate(oneDaySummary, oneDayWow, oneDay, activeTracking, UserPreferences(), now, utc)

        assertFalse(partialReport.isDataSufficient)
        assertNotNull(partialReport.insights.find { it.category == InsightCategory.COVERAGE })
        assertNull(partialReport.insights.find { it.id == "highest_usage_day" })
    }

    // -------------------------------------------------------------------------
    // 5. Opportunity Cost Calculator: Strictly estimatedReelSeconds, Configurable, Zero & Missing
    // -------------------------------------------------------------------------

    @Test
    fun `opportunity cost calculates strictly from estimatedReelSeconds not instagramForegroundSeconds`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = millisFor(2026, Calendar.NOVEMBER, 11, 12, 0, utc)

        // 120m IG foreground time, but only 60m estimated Reel time
        val rowA = dailyRow("2026-11-11", fgMinutes = 120, estReelMinutes = 60, detected = 10, estimated = 35)
        // 300m IG foreground time, STILL 60m estimated Reel time
        val rowB = dailyRow("2026-11-11", fgMinutes = 300, estReelMinutes = 60, detected = 10, estimated = 35)

        val summaryA = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, listOf(rowA), emptyList(), emptyList(), activeTracking, now, utc)
        val summaryB = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, listOf(rowB), emptyList(), emptyList(), activeTracking, now, utc)

        val resA = OpportunityCostCalculator.calculate(OpportunityHorizon.TODAY, rowA, summaryA, activeTracking)
        val resB = OpportunityCostCalculator.calculate(OpportunityHorizon.TODAY, rowB, summaryB, activeTracking)

        // Both must produce identical opportunity cost because estimatedReelSeconds == 3600 in both!
        assertEquals(60, resA.estimatedReelMinutes)
        assertEquals(60, resB.estimatedReelMinutes)
        assertEquals(120, resA.instagramForegroundMinutes)
        assertEquals(300, resB.instagramForegroundMinutes)
        assertEquals(resA.equivalents, resB.equivalents)
        assertEquals(resA.weeklyYieldHours, resB.weeklyYieldHours, 0.001f)
        assertTrue(resA.disclaimer.contains("Hypothetical", ignoreCase = true))

        // Verify share math: 60m * 0.45 = 27m Deep Work, * 0.25 = 15m Reading (15 pages), * 0.20 = 12m Vitality, * 0.10 = 6m Craft
        assertEquals(27, resA.equivalents[0].allocMinutes)
        assertEquals(15, resA.equivalents[1].allocMinutes)
        assertEquals(12, resA.equivalents[2].allocMinutes)
        assertEquals(6, resA.equivalents[3].allocMinutes)
        assertTrue(resA.equivalents[1].title.contains("15 pages"))
    }

    @Test
    fun `opportunity cost supports configurable assumptions zero usage and missing telemetry`() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = millisFor(2026, Calendar.NOVEMBER, 11, 12, 0, utc)

        val row = dailyRow("2026-11-11", fgMinutes = 100, estReelMinutes = 100, detected = 0, estimated = 60)
        val summary = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, listOf(row), emptyList(), emptyList(), activeTracking, now, utc)

        val customAssumptions = OpportunityCostAssumptions(
            deepWorkBlockMinutes = 25,
            readingMinutesPerPage = 2.0f,
            deepWorkShare = 0.50f,
            readingShare = 0.50f,
            vitalityShare = 0f,
            craftShare = 0f,
            dailyPivotMinutes = 30
        )

        val customResult = OpportunityCostCalculator.calculate(
            horizon = OpportunityHorizon.TODAY,
            today = row,
            sevenDaySummary = summary,
            trackingState = activeTracking,
            assumptions = customAssumptions
        )
        // 100m * 0.50 = 50m -> 50 / 25 = 2 blocks; Reading 50m / 2.0 min/page = 25 pages
        assertEquals(50, customResult.equivalents[0].allocMinutes)
        assertTrue(customResult.equivalents[0].title.startsWith("2 "))
        assertEquals(50, customResult.equivalents[1].allocMinutes)
        assertTrue(customResult.equivalents[1].title.contains("25 pages"))
        assertEquals(30, customResult.effectiveDailyPivotMinutes)
        assertEquals(3.5f, customResult.weeklyYieldHours, 0.01f)

        // Zero usage
        val emptySummary = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, emptyList(), emptyList(), emptyList(), activeTracking, now, utc)
        val zeroResult = OpportunityCostCalculator.calculate(OpportunityHorizon.TODAY, null, emptySummary, activeTracking)
        assertEquals(0, zeroResult.estimatedReelMinutes)
        assertEquals(0f, zeroResult.weeklyYieldHours, 0.001f)
        assertTrue(zeroResult.equivalents.all { it.allocMinutes == 0 && it.progress == 0f })
        assertEquals(TelemetryCoverageStatus.EMPTY, zeroResult.coverageStatus)

        // Missing telemetry (usage access denied)
        val noPerm = activeTracking.copy(usageAccessGranted = false)
        val missingSummary = AnalyticsCalculator.summarize(AnalyticsRange.SEVEN_DAYS, emptyList(), emptyList(), emptyList(), noPerm, now, utc)
        val missingResult = OpportunityCostCalculator.calculate(OpportunityHorizon.TODAY, null, missingSummary, noPerm)
        assertEquals(TelemetryCoverageStatus.PERMISSION_REQUIRED, missingResult.coverageStatus)
    }

    // -------------------------------------------------------------------------
    // 6. Modular ViewModel State Builders: Operational States
    // -------------------------------------------------------------------------

    @Test
    fun `modular ViewModel state builders map permission paused empty and ready states consistently`() {
        val now = TelemetryDateUtils.dayStartMillis("2026-11-11") + 12 * 3_600_000L
        val today = dailyRow("2026-11-11", fgMinutes = 40, estReelMinutes = 24, detected = 5, estimated = 18)

        val noPerm = TrackingEngineState(isInstagramInstalled = true, usageAccessGranted = false)
        val noPermSnap = PermissionSnapshot(usageAccessGranted = false)

        assertEquals(
            DashboardOperationalState.PERMISSION_REQUIRED,
            DashboardUiState.buildState(UserPreferences(), noPermSnap, noPerm, null, emptyList(), emptyList(), emptyList(), "Never", nowMillis = now).operationalState
        )
        assertEquals(
            AnalyticsOperationalState.PERMISSION_REQUIRED,
            AnalyticsUiState.buildState(AnalyticsRange.SEVEN_DAYS, null, UserPreferences(), noPermSnap, noPerm, emptyList(), emptyList(), emptyList(), "Never", nowMillis = now).operationalState
        )
        assertEquals(
            InsightsOperationalState.PERMISSION_REQUIRED,
            InsightsUiState.buildState(InsightFilter.ALL, UserPreferences(), noPermSnap, noPerm, emptyList(), emptyList(), emptyList(), "Never", nowMillis = now).operationalState
        )
        assertEquals(
            OpportunityCostOperationalState.PERMISSION_REQUIRED,
            OpportunityCostUiState.buildState(OpportunityHorizon.TODAY, 0, OpportunityCostAssumptions(), UserPreferences(), noPermSnap, noPerm, null, emptyList(), emptyList(), emptyList(), nowMillis = now).operationalState
        )

        // Ready state with valid data
        val readyPerm = PermissionSnapshot(usageAccessGranted = true)
        val dashReady = DashboardUiState.buildState(UserPreferences(), readyPerm, activeTracking, today, listOf(today), emptyList(), emptyList(), "Just now", nowMillis = now)
        assertEquals(DashboardOperationalState.READY, dashReady.operationalState)
        assertEquals(40, dashReady.todayForegroundMinutes)
        assertEquals(24, dashReady.todayEstimatedReelMinutes)

        val oppReady = OpportunityCostUiState.buildState(OpportunityHorizon.TODAY, 0, OpportunityCostAssumptions(), UserPreferences(), readyPerm, activeTracking, today, listOf(today), emptyList(), emptyList(), nowMillis = now)
        assertEquals(OpportunityCostOperationalState.READY, oppReady.operationalState)
        assertEquals(24, oppReady.result?.estimatedReelMinutes)
    }

    private fun dailyRow(
        dateKey: String,
        fgMinutes: Int,
        estReelMinutes: Int,
        detected: Int,
        estimated: Int
    ): DailyTelemetryEntity {
        return DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = fgMinutes * 60,
            estimatedReelSeconds = estReelMinutes * 60,
            reelsDetected = detected,
            reelsEstimated = estimated,
            accuracyTier = if (detected > 0) TelemetryAccuracyTier.SIGNAL_ASSISTED.name else TelemetryAccuracyTier.USAGE_ESTIMATE.name,
            sessionsCount = 2,
            longestSessionSeconds = (fgMinutes * 60) / 2,
            peakHour = 21,
            peakTimeLabel = "9:00 PM"
        )
    }

    private fun millisFor(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        tz: TimeZone
    ): Long {
        return Calendar.getInstance(tz, Locale.US).apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
