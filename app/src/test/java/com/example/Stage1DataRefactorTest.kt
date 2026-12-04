package com.example

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.estimatedReelMinutes
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.UserPreferences
import com.example.data.repository.TelemetryAggregation
import com.example.data.telemetry.PermissionSnapshot
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.ReelMeterUiState
import com.example.ui.viewmodel.ThresholdPreviewTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage1DataRefactorTest {

    @Test
    fun `initial empty UiState exposes strict zero state with no mock defaults`() {
        val emptyState = ReelMeterUiState()

        assertEquals(0, emptyState.todayReels)
        assertEquals(0, emptyState.todayReelsDetected)
        assertEquals(0, emptyState.todayReelsEstimated)
        assertEquals(0, emptyState.todayMinutes)
        assertEquals(0, emptyState.todayEstimatedReelMinutes)
        assertEquals(0, emptyState.todaySessions)
        assertEquals(0, emptyState.todayLongestSessionMin)
        assertEquals("--", emptyState.todayPeakTime)
        assertEquals("--", emptyState.weeklyPeakWindowLabel)
        assertEquals(0, emptyState.weeklyTotalReels)
        assertEquals(0, emptyState.weeklyTotalMinutes)
        assertEquals(0, emptyState.dailyAvgMinutes)
        assertEquals(0f, emptyState.avgSessionMinutes)
        assertEquals(0, emptyState.safeBoundaryStreakDays)
        assertEquals(Triple(0, 0, 0), emptyState.sessionDistributionCounts)
        assertNull(emptyState.todayVsYesterdayPercent)
        assertNull(emptyState.bedtimeHourlyPercent)
        assertNull(emptyState.weeklyPeakDay)
        assertFalse(emptyState.hasPreviousWeekData)
        assertEquals(TelemetryAccuracyTier.UNAVAILABLE, emptyState.todayAccuracyTier)
        assertEquals("Mindful User", emptyState.preferences.userName)
        assertEquals("@local", emptyState.preferences.userHandle)
        assertEquals("", emptyState.preferences.userEmail)
    }

    @Test
    fun `emoji thresholds enforce exact stage1 boundaries and custom normalization`() {
        val defaults = EmojiThresholds()
        assertEquals(30, defaults.lowMax)
        assertEquals(75, defaults.moderateMax)
        assertEquals(150, defaults.highMax)

        assertEquals("😊", defaults.emojiFor(0))
        assertEquals("😊", defaults.emojiFor(30))
        assertEquals("😐", defaults.emojiFor(31))
        assertEquals("😐", defaults.emojiFor(75))
        assertEquals("😵", defaults.emojiFor(76))
        assertEquals("😵", defaults.emojiFor(150))
        assertEquals("🥵", defaults.emojiFor(151))

        assertEquals("0-30 Low usage", defaults.rangeLabelForTier(0))
        assertEquals("31-75 Moderate", defaults.rangeLabelForTier(1))
        assertEquals("76-150 High usage", defaults.rangeLabelForTier(2))
        assertEquals("151+ Friction alert", defaults.rangeLabelForTier(3))

        val normalized = EmojiThresholds(lowMax = 90, moderateMax = 40, highMax = 20).normalized()
        assertEquals(90, normalized.lowMax)
        assertEquals(95, normalized.moderateMax)
        assertEquals(100, normalized.highMax)

        val custom = EmojiThresholds(lowMax = 20, moderateMax = 50, highMax = 100)
        assertEquals("😊", custom.emojiFor(20))
        assertEquals("😐", custom.emojiFor(21))
        assertEquals("😵", custom.emojiFor(80))
        assertEquals("🥵", custom.emojiFor(101))
        assertEquals(125, ThresholdPreviewTier.URGENT.sampleCountFor(custom))
    }

    @Test
    fun `analytics ranges aggregate actual database rows without fake multipliers`() {
        val nowMillis = TelemetryDateUtils.dayStartMillis("2026-10-24") + 12 * 3_600_000L
        val todayKey = TelemetryDateUtils.todayDateKey(nowMillis)
        val yesterdayKey = TelemetryDateUtils.dateKeyDaysAgo(1, nowMillis)
        val tenDaysAgoKey = TelemetryDateUtils.dateKeyDaysAgo(10, nowMillis)

        val todayRow = sampleDaily(todayKey, igMinutes = 40, detected = 20, estimated = 25)
        val yesterdayRow = sampleDaily(yesterdayKey, igMinutes = 20, detected = 10, estimated = 15)
        val olderRow = sampleDaily(tenDaysAgoKey, igMinutes = 60, detected = 0, estimated = 45)

        val stored = listOf(olderRow, yesterdayRow, todayRow)
        val trailing7 = TelemetryAggregation.buildTrailingCalendarWindow(7, stored, nowMillis)

        val baseState = ReelMeterUiState(
            todayDateKey = todayKey,
            today = todayRow,
            weekly = trailing7,
            allDaily = stored
        )

        val todayState = baseState.copy(selectedAnalyticsRange = AnalyticsRange.TODAY)
        assertEquals(25, todayState.rangeTotalReels)
        assertEquals(40, todayState.rangeTotalMinutes)

        val weekState = baseState.copy(selectedAnalyticsRange = AnalyticsRange.SEVEN_DAYS)
        assertEquals(25 + 15, weekState.rangeTotalReels)
        assertEquals(40 + 20, weekState.rangeTotalMinutes)

        val allTimeState = baseState.copy(selectedAnalyticsRange = AnalyticsRange.ALL_TIME)
        assertEquals(25 + 15 + 45, allTimeState.rangeTotalReels)
        assertEquals(40 + 20 + 60, allTimeState.rangeTotalMinutes)
        assertEquals(40, allTimeState.rangeDailyAvgMinutes)
        assertEquals(tenDaysAgoKey, allTimeState.rangePeakDay?.dateKey)
    }

    @Test
    fun `signal and estimate fields stay separated and accuracy tier never overclaims`() {
        val usageOnly = sampleDaily("2026-10-24", igMinutes = 50, detected = 0, estimated = 38)
        assertEquals(0, usageOnly.reelsDetected)
        assertEquals(38, usageOnly.reelsEstimated)
        assertEquals(38, usageOnly.effectiveReelCount())
        assertEquals(50, usageOnly.effectiveInstagramMinutes())
        assertEquals(36, usageOnly.estimatedReelMinutes())
        assertTrue(TelemetryAccuracyTier.USAGE_ESTIMATE.isEstimatedOnly)
        assertFalse(TelemetryAccuracyTier.USAGE_ESTIMATE.label.contains("Exact", ignoreCase = true))

        val signalAssisted = sampleDaily(
            dateKey = "2026-10-24",
            igMinutes = 50,
            detected = 42,
            estimated = 38,
            tier = TelemetryAccuracyTier.SIGNAL_ASSISTED
        )
        assertEquals(42, signalAssisted.reelsDetected)
        assertEquals(38, signalAssisted.reelsEstimated)
        assertEquals(42, signalAssisted.effectiveReelCount())
        assertFalse(TelemetryAccuracyTier.SIGNAL_ASSISTED.label.contains("Exact", ignoreCase = true))

        val usageAccessOnlyState = ReelMeterUiState(
            permissions = PermissionSnapshot(usageAccessGranted = true, accessibilityEnabled = false)
        )
        assertEquals(TelemetryAccuracyTier.USAGE_ESTIMATE, usageAccessOnlyState.todayAccuracyTier)
    }

    @Test
    fun `telemetry aggregation builds trailing calendar window hourly aggregate and exports`() {
        val nowMillis = TelemetryDateUtils.dayStartMillis("2026-10-24") + 10 * 3_600_000L
        val row = sampleDaily("2026-10-24", igMinutes = 30, detected = 12, estimated = 20)
        val window = TelemetryAggregation.buildTrailingCalendarWindow(14, listOf(row), nowMillis)

        assertEquals(14, window.size)
        assertEquals("2026-10-11", window.first().dateKey)
        assertEquals("2026-10-24", window.last().dateKey)
        assertEquals(20, window.last().effectiveReelCount())
        assertEquals(0, window.first().effectiveReelCount())

        val hourly = listOf(
            HourlyUsageEntity("2026-10-23", 21, 600, 420, 5, 8, 1L, SyncStatus.PENDING_UPLOAD.name),
            HourlyUsageEntity("2026-10-24", 21, 900, 600, 9, 10, 2L, SyncStatus.PENDING_UPLOAD.name)
        )
        val aggregated = TelemetryAggregation.aggregateHourlyAcrossDays(hourly)
        assertEquals(24, aggregated.size)
        assertEquals(1500, aggregated[21].instagramForegroundSeconds)
        assertEquals(14, aggregated[21].reelsDetected)
        assertEquals(18, aggregated[21].reelsEstimated)

        val csv = TelemetryAggregation.buildCsvExportString(listOf(row))
        assertTrue(csv.contains("DateKey,Date,Day,InstagramForegroundSec,EstimatedReelSec,ReelsDetected,ReelsEstimated,AccuracyTier"))
        assertTrue(csv.contains("2026-10-24"))

        val json = TelemetryAggregation.buildJsonExportString(UserPreferences(), listOf(row), hourly, 123456L)
        assertTrue(json.contains("\"dateKey\": \"2026-10-24\""))
        assertTrue(json.contains("\"reelsDetected\": 12"))
        assertTrue(json.contains("\"reelsEstimated\": 20"))
    }

    private fun sampleDaily(
        dateKey: String,
        igMinutes: Int,
        detected: Int,
        estimated: Int,
        tier: TelemetryAccuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE
    ): DailyTelemetryEntity {
        val igSec = igMinutes * 60
        return DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = igSec,
            estimatedReelSeconds = (igSec * 0.72f).toInt(),
            reelsDetected = detected,
            reelsEstimated = estimated,
            accuracyTier = tier.name,
            sessionsCount = 2,
            longestSessionSeconds = igSec / 2,
            peakHour = 21,
            peakTimeLabel = "9:00 PM"
        )
    }
}
