package com.example.domain.analytics

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.durationMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.resolvedAccuracyTier
import com.example.data.telemetry.TrackingEngineState
import com.example.ui.viewmodel.AnalyticsRange
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

object AnalyticsCalculator {

    private const val DATE_KEY_PATTERN = "yyyy-MM-dd"

    fun dateKeyFromMillis(
        millis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val sdf = SimpleDateFormat(DATE_KEY_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return sdf.format(Date(millis))
    }

    fun dateKeyDaysAgo(
        daysAgo: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone, Locale.US).apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, -daysAgo)
        }
        return dateKeyFromMillis(cal.timeInMillis, timeZone)
    }

    fun dateKeyPlusDays(
        dateKey: String,
        deltaDays: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = parseDateKey(dateKey, timeZone)
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        return dateKeyFromMillis(cal.timeInMillis, timeZone)
    }

    fun calendarDaysBetweenInclusive(
        startDateKey: String,
        endDateKey: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<String> {
        if (startDateKey > endDateKey) return emptyList()
        val startCal = parseDateKey(startDateKey, timeZone)
        val endCal = parseDateKey(endDateKey, timeZone)
        val result = mutableListOf<String>()
        val cursor = startCal.clone() as Calendar
        var guard = 0
        while (!cursor.after(endCal) && guard < 3650) {
            result.add(dateKeyFromMillis(cursor.timeInMillis, timeZone))
            cursor.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return result
    }

    fun resolveDateWindow(
        range: AnalyticsRange,
        storedDailyRows: List<DailyTelemetryEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): AnalyticsDateWindow {
        val todayKey = dateKeyFromMillis(nowMillis, timeZone)
        val validStored = storedDailyRows
            .filter { it.dateKey.isNotBlank() && it.dateKey <= todayKey }
            .sortedBy { it.dateKey }

        return when (range) {
            AnalyticsRange.TODAY -> AnalyticsDateWindow(
                range = range,
                startDateKey = todayKey,
                endDateKey = todayKey,
                todayDateKey = todayKey,
                dateKeys = listOf(todayKey),
                expectedCalendarDays = 1,
                isCurrentDayIncluded = true,
                isCurrentDayIncomplete = true
            )

            AnalyticsRange.SEVEN_DAYS -> {
                val keys = (6 downTo 0).map { offset -> dateKeyDaysAgo(offset, nowMillis, timeZone) }
                AnalyticsDateWindow(
                    range = range,
                    startDateKey = keys.first(),
                    endDateKey = keys.last(),
                    todayDateKey = todayKey,
                    dateKeys = keys,
                    expectedCalendarDays = 7,
                    isCurrentDayIncluded = true,
                    isCurrentDayIncomplete = true
                )
            }

            AnalyticsRange.THIRTY_DAYS -> {
                val keys = (29 downTo 0).map { offset -> dateKeyDaysAgo(offset, nowMillis, timeZone) }
                AnalyticsDateWindow(
                    range = range,
                    startDateKey = keys.first(),
                    endDateKey = keys.last(),
                    todayDateKey = todayKey,
                    dateKeys = keys,
                    expectedCalendarDays = 30,
                    isCurrentDayIncluded = true,
                    isCurrentDayIncomplete = true
                )
            }

            AnalyticsRange.ALL_TIME -> {
                val activeStored = validStored.filter {
                    it.instagramForegroundSeconds > 0 ||
                        it.estimatedReelSeconds > 0 ||
                        it.reelsDetected > 0 ||
                        it.reelsEstimated > 0
                }
                val earliestKey = (activeStored.firstOrNull() ?: validStored.firstOrNull())?.dateKey
                if (earliestKey == null) {
                    AnalyticsDateWindow(
                        range = range,
                        startDateKey = todayKey,
                        endDateKey = todayKey,
                        todayDateKey = todayKey,
                        dateKeys = emptyList(),
                        expectedCalendarDays = 0,
                        isCurrentDayIncluded = false,
                        isCurrentDayIncomplete = false
                    )
                } else {
                    val keys = calendarDaysBetweenInclusive(earliestKey, todayKey, timeZone)
                    AnalyticsDateWindow(
                        range = range,
                        startDateKey = earliestKey,
                        endDateKey = todayKey,
                        todayDateKey = todayKey,
                        dateKeys = keys,
                        expectedCalendarDays = keys.size.coerceAtLeast(1),
                        isCurrentDayIncluded = true,
                        isCurrentDayIncomplete = true
                    )
                }
            }
        }
    }

    fun summarize(
        range: AnalyticsRange,
        dailyRows: List<DailyTelemetryEntity>,
        hourlyRows: List<HourlyUsageEntity>,
        sessionRows: List<ScrollSessionEntity>,
        trackingState: TrackingEngineState,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): AnalyticsSummary {
        val todayKey = dateKeyFromMillis(nowMillis, timeZone)
        val nonFutureDaily = dailyRows
            .filter { it.dateKey.isNotBlank() && it.dateKey <= todayKey }
            .groupBy { it.dateKey }
            .mapValues { (_, rows) -> rows.maxByOrNull { it.updatedAtMillis } ?: rows.first() }

        val window = resolveDateWindow(
            range = range,
            storedDailyRows = nonFutureDaily.values.toList(),
            nowMillis = nowMillis,
            timeZone = timeZone
        )

        val dailySeries: List<DailyTelemetryEntity> = when (range) {
            AnalyticsRange.TODAY,
            AnalyticsRange.SEVEN_DAYS,
            AnalyticsRange.THIRTY_DAYS -> window.dateKeys.map { key ->
                nonFutureDaily[key] ?: emptyDailyRowForZone(key, timeZone)
            }

            AnalyticsRange.ALL_TIME -> {
                if (window.dateKeys.isEmpty()) {
                    emptyList()
                } else {
                    nonFutureDaily.values
                        .filter { it.dateKey in window.startDateKey..window.endDateKey }
                        .sortedBy { it.dateKey }
                }
            }
        }

        val activeDays = dailySeries.filter { hasActivity(it) }
        val recordedDaysCount = activeDays.size
        val totalForegroundSec = dailySeries.sumOf { it.instagramForegroundSeconds.coerceAtLeast(0) }
        val totalEstReelSec = dailySeries.sumOf { it.estimatedReelSeconds.coerceAtLeast(0) }
        val totalReelsDetected = dailySeries.sumOf { it.reelsDetected.coerceAtLeast(0) }
        val totalReelsEstimated = dailySeries.sumOf { it.reelsEstimated.coerceAtLeast(0) }
        val totalEffectiveReels = dailySeries.sumOf { it.effectiveReelCount().coerceAtLeast(0) }

        val avgForegroundSec = if (recordedDaysCount > 0) {
            (totalForegroundSec.toDouble() / recordedDaysCount).roundToInt()
        } else 0

        val avgEstReelSec = if (recordedDaysCount > 0) {
            (totalEstReelSec.toDouble() / recordedDaysCount).roundToInt()
        } else 0

        val avgReels = if (recordedDaysCount > 0) {
            (totalEffectiveReels.toDouble() / recordedDaysCount).roundToInt()
        } else 0

        val filteredHourly = hourlyRows.filter {
            it.dateKey.isNotBlank() &&
                it.dateKey <= todayKey &&
                it.dateKey >= window.startDateKey &&
                it.dateKey <= window.endDateKey
        }
        val hourlyAggregate = aggregateHourly(filteredHourly)
        val hasReliableHourly = hourlyAggregate.any {
            it.instagramForegroundSeconds > 0 || it.reelsDetected > 0 || it.reelsEstimated > 0
        }

        val peakHourRow = if (hasReliableHourly) {
            hourlyAggregate.maxByOrNull {
                it.instagramForegroundSeconds * 60 + it.effectiveReelCount()
            }?.takeIf { it.instagramForegroundSeconds > 0 || it.effectiveReelCount() > 0 }
        } else null

        val peakHour = peakHourRow?.hour
        val peakWindowLabel = if (peakHour != null) {
            val start = TelemetryDateUtils.formatPeakHourLabel(peakHour)
            val end = TelemetryDateUtils.formatPeakHourLabel((peakHour + 1) % 24)
            "$start – $end"
        } else "--"

        val eveningSharePercent = if (hasReliableHourly) {
            val totalHourlySec = hourlyAggregate.sumOf { it.instagramForegroundSeconds }
            if (totalHourlySec > 0) {
                val lateSec = hourlyAggregate.filter { it.hour in 20..23 }.sumOf { it.instagramForegroundSeconds }
                ((lateSec.toFloat() / totalHourlySec.toFloat()) * 100f).roundToInt()
            } else {
                val totalHourlyReels = hourlyAggregate.sumOf { it.effectiveReelCount() }
                if (totalHourlyReels > 0) {
                    val lateReels = hourlyAggregate.filter { it.hour in 20..23 }.sumOf { it.effectiveReelCount() }
                    ((lateReels.toFloat() / totalHourlyReels.toFloat()) * 100f).roundToInt()
                } else null
            }
        } else null

        val filteredSessions = sessionRows.filter {
            it.dateKey.isNotBlank() &&
                it.dateKey <= todayKey &&
                it.dateKey >= window.startDateKey &&
                it.dateKey <= window.endDateKey
        }
        val sessionDist = SessionDistribution(
            quickCount = filteredSessions.count { it.durationMinutes() < 2 },
            mediumCount = filteredSessions.count { it.durationMinutes() in 2..15 },
            deepCount = filteredSessions.count { it.durationMinutes() > 15 }
        )
        val avgSessionMin = if (filteredSessions.isNotEmpty()) {
            filteredSessions.map { it.instagramForegroundSeconds / 60f }.average().toFloat()
        } else 0f

        val longestSessionRow = filteredSessions.maxByOrNull { it.instagramForegroundSeconds }
        val longestSessionSecFromDays = activeDays.maxOfOrNull { it.longestSessionSeconds } ?: 0
        val longestSessionSeconds = maxOf(
            longestSessionRow?.instagramForegroundSeconds ?: 0,
            longestSessionSecFromDays
        )
        val longestSessionDayLabel = when {
            longestSessionRow != null -> {
                val cal = Calendar.getInstance(timeZone, Locale.US).apply {
                    timeInMillis = longestSessionRow.startTimeMillis
                }
                val dayShort = SimpleDateFormat("EEE", Locale.US).apply { this.timeZone = timeZone }.format(cal.time)
                val timeStr = SimpleDateFormat("h:mm a", Locale.US).apply { this.timeZone = timeZone }.format(cal.time)
                "$dayShort @ $timeStr"
            }
            else -> {
                val dayWithLongest = activeDays.maxByOrNull { it.longestSessionSeconds }
                if (dayWithLongest != null && dayWithLongest.longestSessionSeconds > 0) {
                    "${dayWithLongest.fullDayName.take(3)} (${dayWithLongest.peakTimeLabel})"
                } else "--"
            }
        }

        val peakDay = activeDays.maxWithOrNull(
            compareBy<DailyTelemetryEntity> { it.instagramForegroundSeconds }
                .thenBy { it.effectiveReelCount() }
        )

        val hasData = recordedDaysCount > 0 || totalForegroundSec > 0 || totalEffectiveReels > 0

        val resolvedTier = when {
            activeDays.any { it.resolvedAccuracyTier() == TelemetryAccuracyTier.SIGNAL_ASSISTED } ->
                TelemetryAccuracyTier.SIGNAL_ASSISTED
            activeDays.any { it.resolvedAccuracyTier() == TelemetryAccuracyTier.USAGE_ESTIMATE } ->
                TelemetryAccuracyTier.USAGE_ESTIMATE
            activeDays.any { it.resolvedAccuracyTier() == TelemetryAccuracyTier.MANUAL_LOG } ->
                TelemetryAccuracyTier.MANUAL_LOG
            trackingState.usageAccessGranted && trackingState.accessibilityEnabled ->
                TelemetryAccuracyTier.SIGNAL_ASSISTED
            trackingState.usageAccessGranted ->
                TelemetryAccuracyTier.USAGE_ESTIMATE
            else -> TelemetryAccuracyTier.UNAVAILABLE
        }

        val coverageStatus = resolveCoverageStatus(
            trackingState = trackingState,
            hasData = hasData,
            recordedDaysCount = recordedDaysCount,
            expectedCalendarDays = window.expectedCalendarDays
        )

        val avgConfidencePercent = if (activeDays.isNotEmpty()) {
            val dayConfidences = activeDays.map { day ->
                when {
                    day.detectionConfidencePercent > 0 -> day.detectionConfidencePercent
                    day.resolvedAccuracyTier() == TelemetryAccuracyTier.MANUAL_LOG -> 100
                    day.resolvedAccuracyTier() == TelemetryAccuracyTier.SIGNAL_ASSISTED -> 75
                    day.resolvedAccuracyTier() == TelemetryAccuracyTier.USAGE_ESTIMATE -> 55
                    else -> 0
                }
            }
            dayConfidences.average().roundToInt().coerceIn(0, 100)
        } else if (trackingState.dailyConfidencePercent > 0) {
            trackingState.dailyConfidencePercent
        } else {
            0
        }

        return AnalyticsSummary(
            range = range,
            window = window,
            instagramForegroundSeconds = totalForegroundSec,
            estimatedReelSeconds = totalEstReelSec,
            verifiedReelsDetected = totalReelsDetected,
            reelsEstimated = totalReelsEstimated,
            effectiveReelCount = totalEffectiveReels,
            recordedDaysCount = recordedDaysCount,
            expectedCalendarDays = window.expectedCalendarDays,
            dailyAvgForegroundSeconds = avgForegroundSec,
            dailyAvgEstimatedReelSeconds = avgEstReelSec,
            dailyAvgReels = avgReels,
            dailySeries = dailySeries,
            hourlyAggregate = hourlyAggregate,
            sessions = filteredSessions,
            sessionsCount = filteredSessions.size.takeIf { it > 0 } ?: dailySeries.sumOf { it.sessionsCount },
            avgSessionMinutes = avgSessionMin,
            longestSessionSeconds = longestSessionSeconds,
            longestSessionDayLabel = longestSessionDayLabel,
            peakDay = peakDay,
            peakHour = peakHour,
            peakWindowLabel = peakWindowLabel,
            eveningSharePercent = eveningSharePercent,
            sessionDistribution = sessionDist,
            hasData = hasData,
            hasReliableHourlyData = hasReliableHourly,
            accuracyTier = resolvedTier,
            coverageStatus = coverageStatus,
            averageConfidencePercent = avgConfidencePercent
        )
    }

    fun computeWeekOverWeek(
        dailyRows: List<DailyTelemetryEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        weekStartDay: Int = Calendar.MONDAY,
        timeZone: TimeZone = TimeZone.getDefault()
    ): WeekOverWeekComparison {
        val todayKey = dateKeyFromMillis(nowMillis, timeZone)
        val nonFutureByKey = dailyRows
            .filter { it.dateKey.isNotBlank() && it.dateKey <= todayKey }
            .groupBy { it.dateKey }
            .mapValues { (_, rows) -> rows.maxByOrNull { it.updatedAtMillis } ?: rows.first() }

        val todayCal = parseDateKey(todayKey, timeZone)
        val currentWeekStartCal = (todayCal.clone() as Calendar).apply {
            while (get(Calendar.DAY_OF_WEEK) != weekStartDay) {
                add(Calendar.DAY_OF_YEAR, -1)
            }
        }
        val currentStartKey = dateKeyFromMillis(currentWeekStartCal.timeInMillis, timeZone)
        val currentKeys = calendarDaysBetweenInclusive(currentStartKey, todayKey, timeZone)
        val daysElapsed = currentKeys.size.coerceIn(1, 7)

        val prevWeekStartCal = (currentWeekStartCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -7)
        }
        val prevFullStartKey = dateKeyFromMillis(prevWeekStartCal.timeInMillis, timeZone)
        val prevFullEndKey = dateKeyPlusDays(prevFullStartKey, 6, timeZone)
        val prevEquivalentEndKey = dateKeyPlusDays(prevFullStartKey, daysElapsed - 1, timeZone)

        val prevEquivalentKeys = calendarDaysBetweenInclusive(prevFullStartKey, prevEquivalentEndKey, timeZone)
        val prevFullKeys = calendarDaysBetweenInclusive(prevFullStartKey, prevFullEndKey, timeZone)

        val currentRows = currentKeys.map { nonFutureByKey[it] ?: emptyDailyRowForZone(it, timeZone) }
        val prevEqRows = prevEquivalentKeys.map { nonFutureByKey[it] ?: emptyDailyRowForZone(it, timeZone) }
        val prevFullRows = prevFullKeys.map { nonFutureByKey[it] ?: emptyDailyRowForZone(it, timeZone) }

        val currFg = currentRows.sumOf { it.instagramForegroundSeconds.coerceAtLeast(0) }
        val prevEqFg = prevEqRows.sumOf { it.instagramForegroundSeconds.coerceAtLeast(0) }
        val prevFullFg = prevFullRows.sumOf { it.instagramForegroundSeconds.coerceAtLeast(0) }

        val currEstReel = currentRows.sumOf { it.estimatedReelSeconds.coerceAtLeast(0) }
        val prevEqEstReel = prevEqRows.sumOf { it.estimatedReelSeconds.coerceAtLeast(0) }
        val prevFullEstReel = prevFullRows.sumOf { it.estimatedReelSeconds.coerceAtLeast(0) }

        val currReels = currentRows.sumOf { it.effectiveReelCount().coerceAtLeast(0) }
        val prevEqReels = prevEqRows.sumOf { it.effectiveReelCount().coerceAtLeast(0) }
        val prevFullReels = prevFullRows.sumOf { it.effectiveReelCount().coerceAtLeast(0) }

        val fgDelta = currFg - prevEqFg
        val estReelDelta = currEstReel - prevEqEstReel
        val reelsDelta = currReels - prevEqReels

        val fgPct = if (prevEqFg > 0) ((fgDelta.toFloat() / prevEqFg.toFloat()) * 100f) else null
        val estReelPct = if (prevEqEstReel > 0) ((estReelDelta.toFloat() / prevEqEstReel.toFloat()) * 100f) else null
        val reelsPct = if (prevEqReels > 0) ((reelsDelta.toFloat() / prevEqReels.toFloat()) * 100f) else null

        val currentActiveDays = currentRows.count { hasActivity(it) }
        val prevEqActiveDays = prevEqRows.count { hasActivity(it) }
        val hasCurrent = currFg > 0 || currEstReel > 0 || currReels > 0
        val hasPrevEq = prevEqFg > 0 || prevEqEstReel > 0 || prevEqReels > 0
        val hasPrevFull = prevFullFg > 0 || prevFullEstReel > 0 || prevFullReels > 0
        val isIncomplete = daysElapsed < 7

        val label = if (isIncomplete) {
            "First ${daysElapsed}d vs Prior ${daysElapsed}d (Partial Week)"
        } else {
            "7d vs Prior 7d"
        }

        return WeekOverWeekComparison(
            currentPeriodStartKey = currentStartKey,
            currentPeriodEndKey = todayKey,
            previousEquivalentStartKey = prevFullStartKey,
            previousEquivalentEndKey = prevEquivalentEndKey,
            previousFullWeekStartKey = prevFullStartKey,
            previousFullWeekEndKey = prevFullEndKey,
            currentDaysElapsed = daysElapsed,
            isCurrentWeekIncomplete = isIncomplete,
            currentForegroundSeconds = currFg,
            previousEquivalentForegroundSeconds = prevEqFg,
            previousFullWeekForegroundSeconds = prevFullFg,
            currentEstimatedReelSeconds = currEstReel,
            previousEquivalentEstimatedReelSeconds = prevEqEstReel,
            previousFullWeekEstimatedReelSeconds = prevFullEstReel,
            currentReelsCount = currReels,
            previousEquivalentReelsCount = prevEqReels,
            previousFullWeekReelsCount = prevFullReels,
            foregroundDeltaSeconds = fgDelta,
            estimatedReelDeltaSeconds = estReelDelta,
            reelsDeltaCount = reelsDelta,
            foregroundPercentageChange = fgPct,
            estimatedReelPercentageChange = estReelPct,
            reelsPercentageChange = reelsPct,
            hasCurrentData = hasCurrent,
            hasEquivalentPreviousData = hasPrevEq,
            hasFullPreviousWeekData = hasPrevFull,
            currentActiveDays = currentActiveDays,
            previousEquivalentActiveDays = prevEqActiveDays,
            comparisonPeriodLabel = label
        )
    }

    fun resolveCoverageStatus(
        trackingState: TrackingEngineState,
        hasData: Boolean,
        recordedDaysCount: Int,
        expectedCalendarDays: Int
    ): TelemetryCoverageStatus {
        return when {
            !trackingState.isInstagramInstalled && !hasData -> TelemetryCoverageStatus.INSTAGRAM_NOT_INSTALLED
            !trackingState.usageAccessGranted && !hasData -> TelemetryCoverageStatus.PERMISSION_REQUIRED
            trackingState.isTrackingPaused -> TelemetryCoverageStatus.TRACKING_PAUSED
            !hasData -> TelemetryCoverageStatus.EMPTY
            expectedCalendarDays > 1 && recordedDaysCount < expectedCalendarDays -> TelemetryCoverageStatus.PARTIAL
            !trackingState.usageAccessGranted -> TelemetryCoverageStatus.PARTIAL
            else -> TelemetryCoverageStatus.COMPLETE
        }
    }

    private fun aggregateHourly(rows: List<HourlyUsageEntity>): List<HourlyUsageEntity> {
        val grouped = rows.groupBy { it.hour }
        return (0..23).map { hour ->
            val bucket = grouped[hour].orEmpty()
            HourlyUsageEntity(
                dateKey = "aggregate",
                hour = hour,
                instagramForegroundSeconds = bucket.sumOf { it.instagramForegroundSeconds.coerceAtLeast(0) },
                estimatedReelSeconds = bucket.sumOf { it.estimatedReelSeconds.coerceAtLeast(0) },
                reelsDetected = bucket.sumOf { it.reelsDetected.coerceAtLeast(0) },
                reelsEstimated = bucket.sumOf { it.reelsEstimated.coerceAtLeast(0) },
                updatedAtMillis = bucket.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                syncState = SyncStatus.SYNCED.name
            )
        }
    }

    private fun hasActivity(row: DailyTelemetryEntity): Boolean {
        return row.instagramForegroundSeconds > 0 ||
            row.estimatedReelSeconds > 0 ||
            row.reelsDetected > 0 ||
            row.reelsEstimated > 0
    }

    private fun parseDateKey(dateKey: String, timeZone: TimeZone): Calendar {
        val sdf = SimpleDateFormat(DATE_KEY_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
            isLenient = false
        }
        val parsed = runCatching { sdf.parse(dateKey) }.getOrNull() ?: Date()
        return Calendar.getInstance(timeZone, Locale.US).apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    private fun emptyDailyRowForZone(dateKey: String, timeZone: TimeZone): DailyTelemetryEntity {
        val cal = parseDateKey(dateKey, timeZone)
        val dateLabel = SimpleDateFormat("EEE, MMM d", Locale.US).apply { this.timeZone = timeZone }.format(cal.time)
        val fullDay = SimpleDateFormat("EEEE", Locale.US).apply { this.timeZone = timeZone }.format(cal.time)
        val shortDay = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "M"
            Calendar.TUESDAY -> "T"
            Calendar.WEDNESDAY -> "W"
            Calendar.THURSDAY -> "T"
            Calendar.FRIDAY -> "F"
            Calendar.SATURDAY -> "S"
            Calendar.SUNDAY -> "S"
            else -> "?"
        }
        return DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = cal.timeInMillis,
            dateLabel = dateLabel,
            shortDay = shortDay,
            fullDayName = fullDay,
            instagramForegroundSeconds = 0,
            estimatedReelSeconds = 0,
            reelsDetected = 0,
            reelsEstimated = 0,
            accuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
            sessionsCount = 0,
            longestSessionSeconds = 0,
            peakHour = -1,
            peakTimeLabel = "--",
            lastProcessedEventMillis = 0L,
            syncState = SyncStatus.SYNCED.name,
            lastSyncedAtMillis = null,
            updatedAtMillis = 0L
        )
    }

    fun formatDurationSeconds(seconds: Int): String {
        val mins = seconds.coerceAtLeast(0) / 60
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m" else "${m}m"
    }
}
