package com.example

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferences
import com.example.ui.viewmodel.ReelMeterUiState
import com.example.ui.viewmodel.formatHour24
import com.example.ui.viewmodel.formatMinutesToHoursMins
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun `quota progress and status emoji reflect daily reel count`() {
        val dateKey = "2026-10-24"
        val state = ReelMeterUiState(
            todayDateKey = dateKey,
            preferences = UserPreferences(dailyReelQuota = 150),
            today = DailyTelemetryEntity(
                dateKey = dateKey,
                dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
                dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
                shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
                fullDayName = TelemetryDateUtils.fullDayName(dateKey),
                instagramForegroundSeconds = 154 * 60,
                estimatedReelSeconds = 110 * 60,
                reelsDetected = 127,
                reelsEstimated = 120,
                accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
                sessionsCount = 16,
                longestSessionSeconds = 42 * 60,
                peakHour = 13,
                peakTimeLabel = "1:00 PM"
            )
        )
        assertEquals(84, state.quotaPercentInt)
        assertEquals("😵", state.currentStatusEmoji)
        assertEquals("Elevated usage", state.currentStatusLabel)
    }

    @Test
    fun `session distribution counts group categories accurately`() {
        val sessions = listOf(
            ScrollSessionEntity(
                sessionId = "s1",
                dateKey = "2026-10-24",
                startTimeMillis = 1000L,
                endTimeMillis = 61_000L,
                instagramForegroundSeconds = 60,
                estimatedReelSeconds = 45,
                reelsDetected = 3,
                reelsEstimated = 0,
                category = "Quick peek"
            ),
            ScrollSessionEntity(
                sessionId = "s2",
                dateKey = "2026-10-24",
                startTimeMillis = 2000L,
                endTimeMillis = 62_000L,
                instagramForegroundSeconds = 60,
                estimatedReelSeconds = 45,
                reelsDetected = 4,
                reelsEstimated = 0,
                category = "Quick peek"
            ),
            ScrollSessionEntity(
                sessionId = "s3",
                dateKey = "2026-10-24",
                startTimeMillis = 3000L,
                endTimeMillis = 483_000L,
                instagramForegroundSeconds = 480,
                estimatedReelSeconds = 360,
                reelsDetected = 12,
                reelsEstimated = 0,
                category = "Medium scroll"
            ),
            ScrollSessionEntity(
                sessionId = "s4",
                dateKey = "2026-10-24",
                startTimeMillis = 4000L,
                endTimeMillis = 1_504_000L,
                instagramForegroundSeconds = 1500,
                estimatedReelSeconds = 1100,
                reelsDetected = 30,
                reelsEstimated = 0,
                category = "Deep binge"
            )
        )
        val state = ReelMeterUiState(sessions = sessions)
        assertEquals(Triple(2, 1, 1), state.sessionDistributionCounts)
    }

    @Test
    fun `time formatting utilities format hours and 24h clock properly`() {
        assertEquals("2h 34m", formatMinutesToHoursMins(154))
        assertEquals("42m", formatMinutesToHoursMins(42))
        assertEquals("9:00 PM", formatHour24(21))
        assertEquals("12:00 AM", formatHour24(0))
    }
}
