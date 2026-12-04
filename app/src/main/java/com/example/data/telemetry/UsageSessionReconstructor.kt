package com.example.data.telemetry

import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Pure-Kotlin deterministic reconstructor that converts raw Android UsageEvents signals
 * into validated Instagram foreground intervals, midnight-split daily/hourly deltas,
 * and ScrollSessionEntity records without inflating Reels estimates.
 */
object UsageSessionReconstructor {

    const val ESTIMATED_REEL_TIME_RATIO = 0.65f
    const val ESTIMATED_SECONDS_PER_REEL = 25f
    const val MIN_ESTIMATE_FG_SECONDS = 15
    const val INTERNAL_TRANSITION_MERGE_GAP_MS = 2_000L
    const val MAX_SINGLE_SESSION_MS = 4 * 3_600_000L
    const val ORPHAN_SESSION_CAP_MS = 15 * 60_000L
    const val FUTURE_SKEW_TOLERANCE_MS = 5_000L

    private data class DedupKey(
        val signalType: UsageSignalType,
        val packageName: String,
        val className: String?,
        val timestampMillis: Long
    )

    private data class CoalescedSession(
        val startTimeMillis: Long,
        val endTimeMillis: Long,
        val activeForegroundMillis: Long
    )

    private data class MutableDailyAccumulator(
        var igSeconds: Int = 0,
        var estReelSeconds: Int = 0,
        var reelsEstimated: Int = 0,
        var sessionsCount: Int = 0,
        var longestSessionSeconds: Int = 0
    )

    private data class MutableHourlyAccumulator(
        var igSeconds: Int = 0,
        var estReelSeconds: Int = 0,
        var reelsEstimated: Int = 0
    )

    fun reconstruct(
        rawSignals: List<RawUsageSignal>,
        checkpointMillis: Long,
        initialOpenSessionStartMillis: Long,
        queryEndMillis: Long
    ): UsageReconstructionResult {
        val sortedUnique = mutableListOf<RawUsageSignal>()
        val seen = HashSet<DedupKey>(rawSignals.size)
        var skippedCount = 0

        val orderedInput = rawSignals.sortedWith(
            compareBy<RawUsageSignal>(
                { it.timestampMillis },
                { signalPriority(it.signalType) },
                { it.packageName },
                { it.className.orEmpty() }
            )
        )

        for (signal in orderedInput) {
            if (signal.timestampMillis <= 0L ||
                signal.timestampMillis <= checkpointMillis ||
                signal.timestampMillis > queryEndMillis + FUTURE_SKEW_TOLERANCE_MS
            ) {
                skippedCount++
                continue
            }
            val key = DedupKey(
                signalType = signal.signalType,
                packageName = signal.packageName,
                className = signal.className,
                timestampMillis = signal.timestampMillis
            )
            if (seen.add(key)) {
                sortedUnique.add(signal)
            } else {
                skippedCount++
            }
        }

        var openStartMillis = initialOpenSessionStartMillis
            .takeIf { it in 1L..queryEndMillis } ?: 0L
        val openActivities = mutableSetOf<String>()
        var isScreenOff = false
        var latestEventMillis = checkpointMillis
        val intervals = mutableListOf<ReconstructedInterval>()

        fun closeOpenSession(endTimeMillis: Long, endedBy: String) {
            if (openStartMillis <= 0L) return
            if (endTimeMillis <= openStartMillis) {
                openStartMillis = 0L
                openActivities.clear()
                return
            }
            val rawSpan = endTimeMillis - openStartMillis
            val (effectiveEnd, reason) = if (rawSpan > MAX_SINGLE_SESSION_MS) {
                (openStartMillis + ORPHAN_SESSION_CAP_MS) to "MISSING_CLOSE_CAP"
            } else {
                endTimeMillis to endedBy
            }
            if (effectiveEnd - openStartMillis >= 1_000L) {
                intervals.add(
                    ReconstructedInterval(
                        startTimeMillis = openStartMillis,
                        endTimeMillis = effectiveEnd,
                        endedBy = reason
                    )
                )
            }
            openStartMillis = 0L
            openActivities.clear()
        }

        for (signal in sortedUnique) {
            if (signal.timestampMillis > latestEventMillis) {
                latestEventMillis = signal.timestampMillis
            }
            when (signal.signalType) {
                UsageSignalType.INSTAGRAM_FOREGROUND -> {
                    isScreenOff = false
                    if (openStartMillis <= 0L) {
                        openStartMillis = signal.timestampMillis
                    } else if (signal.timestampMillis - openStartMillis > MAX_SINGLE_SESSION_MS) {
                        // Previous session never saw a close event before a long stale gap; cap it cleanly.
                        closeOpenSession(signal.timestampMillis, "STALE_RESET")
                        openStartMillis = signal.timestampMillis
                    }
                    signal.className?.takeIf { it.isNotBlank() }?.let { openActivities.add(it) }
                }

                UsageSignalType.INSTAGRAM_BACKGROUND -> {
                    if (openStartMillis > 0L) {
                        val cls = signal.className?.takeIf { it.isNotBlank() }
                        if (cls != null && openActivities.isNotEmpty()) {
                            openActivities.remove(cls)
                            if (openActivities.isEmpty()) {
                                closeOpenSession(signal.timestampMillis, "BACKGROUND")
                            }
                        } else {
                            closeOpenSession(signal.timestampMillis, "BACKGROUND")
                        }
                    }
                }

                UsageSignalType.INSTAGRAM_STOPPED -> {
                    if (openStartMillis > 0L) {
                        val cls = signal.className?.takeIf { it.isNotBlank() }
                        if (cls != null && openActivities.isNotEmpty()) {
                            openActivities.remove(cls)
                            if (openActivities.isEmpty()) {
                                closeOpenSession(signal.timestampMillis, "STOPPED")
                            }
                        } else if (openActivities.isEmpty()) {
                            closeOpenSession(signal.timestampMillis, "STOPPED")
                        }
                    }
                }

                UsageSignalType.OTHER_APP_FOREGROUND -> {
                    closeOpenSession(signal.timestampMillis, "OTHER_APP")
                }

                UsageSignalType.SCREEN_NON_INTERACTIVE -> {
                    isScreenOff = true
                    closeOpenSession(signal.timestampMillis, "SCREEN_OFF")
                }

                UsageSignalType.KEYGUARD_SHOWN -> {
                    closeOpenSession(signal.timestampMillis, "KEYGUARD")
                }

                UsageSignalType.DEVICE_SHUTDOWN -> {
                    closeOpenSession(signal.timestampMillis, "SHUTDOWN")
                }

                UsageSignalType.SCREEN_INTERACTIVE -> {
                    isScreenOff = false
                }
            }
        }

        // If an open session persisted past MAX_SINGLE_SESSION_MS without any close event, cap it now.
        if (openStartMillis > 0L && (queryEndMillis - openStartMillis) > MAX_SINGLE_SESSION_MS) {
            closeOpenSession(queryEndMillis, "ORPHAN_TIMEOUT")
        }

        val coalescedSessions = coalesceInternalTransitions(intervals)
        val dailyMap = linkedMapOf<String, MutableDailyAccumulator>()
        val hourlyMap = linkedMapOf<Pair<String, Int>, MutableHourlyAccumulator>()
        val sessionEntities = mutableListOf<ScrollSessionEntity>()

        for (session in coalescedSessions) {
            splitSessionAcrossDaysAndHours(
                session = session,
                queryEndMillis = queryEndMillis,
                sessionEntities = sessionEntities,
                dailyMap = dailyMap,
                hourlyMap = hourlyMap
            )
        }

        val dailyDeltas = dailyMap.entries.map { (dateKey, acc) ->
            DailyTelemetryDelta(
                dateKey = dateKey,
                instagramForegroundSeconds = acc.igSeconds,
                estimatedReelSeconds = acc.estReelSeconds,
                reelsEstimated = acc.reelsEstimated,
                sessionsCount = acc.sessionsCount,
                longestSessionSeconds = acc.longestSessionSeconds
            )
        }.sortedBy { it.dateKey }

        val hourlyDeltas = hourlyMap.entries.map { (key, acc) ->
            HourlyTelemetryDelta(
                dateKey = key.first,
                hour = key.second,
                instagramForegroundSeconds = acc.igSeconds,
                estimatedReelSeconds = acc.estReelSeconds,
                reelsEstimated = acc.reelsEstimated
            )
        }.sortedWith(compareBy({ it.dateKey }, { it.hour }))

        return UsageReconstructionResult(
            intervals = intervals,
            sessions = sessionEntities,
            dailyDeltas = dailyDeltas,
            hourlyDeltas = hourlyDeltas,
            totalInstagramForegroundSeconds = dailyDeltas.sumOf { it.instagramForegroundSeconds },
            totalEstimatedReelSeconds = dailyDeltas.sumOf { it.estimatedReelSeconds },
            totalReelsEstimated = dailyDeltas.sumOf { it.reelsEstimated },
            newCheckpointMillis = maxOf(checkpointMillis, latestEventMillis),
            openSessionStartMillis = if (!isScreenOff) openStartMillis else 0L,
            isInstagramCurrentlyForeground = openStartMillis > 0L && !isScreenOff,
            processedEventCount = sortedUnique.size,
            skippedDuplicateOrStaleCount = skippedCount
        )
    }

    private fun coalesceInternalTransitions(
        intervals: List<ReconstructedInterval>
    ): List<CoalescedSession> {
        if (intervals.isEmpty()) return emptyList()
        val result = mutableListOf<CoalescedSession>()
        var curStart = intervals[0].startTimeMillis
        var curEnd = intervals[0].endTimeMillis
        var curFgMillis = intervals[0].durationMillis
        var curEndedBy = intervals[0].endedBy

        for (i in 1 until intervals.size) {
            val next = intervals[i]
            val gap = next.startTimeMillis - curEnd
            val isInternalTransition = (curEndedBy == "BACKGROUND" || curEndedBy == "STOPPED") &&
                gap in 0L..INTERNAL_TRANSITION_MERGE_GAP_MS
            if (isInternalTransition) {
                curEnd = maxOf(curEnd, next.endTimeMillis)
                curFgMillis += next.durationMillis
                curEndedBy = next.endedBy
            } else {
                result.add(CoalescedSession(curStart, curEnd, curFgMillis))
                curStart = next.startTimeMillis
                curEnd = next.endTimeMillis
                curFgMillis = next.durationMillis
                curEndedBy = next.endedBy
            }
        }
        result.add(CoalescedSession(curStart, curEnd, curFgMillis))
        return result
    }

    private fun splitSessionAcrossDaysAndHours(
        session: CoalescedSession,
        queryEndMillis: Long,
        sessionEntities: MutableList<ScrollSessionEntity>,
        dailyMap: MutableMap<String, MutableDailyAccumulator>,
        hourlyMap: MutableMap<Pair<String, Int>, MutableHourlyAccumulator>
    ) {
        val totalWallSpanMs = (session.endTimeMillis - session.startTimeMillis).coerceAtLeast(1L)
        val totalFgSeconds = (session.activeForegroundMillis / 1000L).toInt().coerceAtLeast(1)

        // First enumerate day spans [sliceStart, sliceEnd]
        data class DaySlice(val dateKey: String, val startMs: Long, val endMs: Long)
        val daySlices = mutableListOf<DaySlice>()
        var cursor = session.startTimeMillis
        while (cursor < session.endTimeMillis) {
            val dateKey = TelemetryDateUtils.dateKeyFromMillis(cursor)
            val nextMidnight = TelemetryDateUtils.dayEndMillis(dateKey) + 1L
            val sliceEnd = minOf(session.endTimeMillis, nextMidnight)
            if (sliceEnd > cursor) {
                daySlices.add(DaySlice(dateKey, cursor, sliceEnd))
            }
            cursor = if (sliceEnd > cursor) sliceEnd else cursor + 1L
        }
        if (daySlices.isEmpty()) return

        // Allocate foreground seconds cleanly across day slices without drift.
        var remainingDayFgSeconds = totalFgSeconds
        val lastDayIdx = daySlices.lastIndex

        daySlices.forEachIndexed { idx, daySlice ->
            val sliceWallSpan = daySlice.endMs - daySlice.startMs
            val sliceFgSeconds = if (idx == lastDayIdx) {
                remainingDayFgSeconds.coerceAtLeast(1)
            } else {
                val proportional = ((totalFgSeconds.toDouble() * sliceWallSpan.toDouble()) / totalWallSpanMs.toDouble())
                    .roundToInt()
                    .coerceIn(1, (remainingDayFgSeconds - (lastDayIdx - idx)).coerceAtLeast(1))
                remainingDayFgSeconds -= proportional
                proportional
            }

            val sliceEstReelSeconds = estimateReelSeconds(sliceFgSeconds)
            val sliceEstReels = estimateReelCount(sliceFgSeconds, sliceEstReelSeconds)

            sessionEntities.add(
                ScrollSessionEntity(
                    sessionId = "ue_${daySlice.dateKey}_${daySlice.startMs}",
                    dateKey = daySlice.dateKey,
                    startTimeMillis = daySlice.startMs,
                    endTimeMillis = daySlice.endMs,
                    instagramForegroundSeconds = sliceFgSeconds,
                    estimatedReelSeconds = sliceEstReelSeconds,
                    reelsDetected = 0,
                    reelsEstimated = sliceEstReels,
                    accuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
                    source = "USAGE_EVENTS",
                    category = classifySessionCategory(sliceFgSeconds),
                    syncState = SyncStatus.PENDING_UPLOAD.name,
                    updatedAtMillis = queryEndMillis,
                    deleted = false
                )
            )

            val dailyAcc = dailyMap.getOrPut(daySlice.dateKey) { MutableDailyAccumulator() }
            dailyAcc.igSeconds += sliceFgSeconds
            dailyAcc.estReelSeconds += sliceEstReelSeconds
            dailyAcc.reelsEstimated += sliceEstReels
            dailyAcc.sessionsCount += 1
            dailyAcc.longestSessionSeconds = maxOf(dailyAcc.longestSessionSeconds, sliceFgSeconds)

            allocateHourlySlices(
                dateKey = daySlice.dateKey,
                startMs = daySlice.startMs,
                endMs = daySlice.endMs,
                totalSliceFgSeconds = sliceFgSeconds,
                totalSliceEstReelSeconds = sliceEstReelSeconds,
                totalSliceEstReels = sliceEstReels,
                hourlyMap = hourlyMap
            )
        }
    }

    private fun allocateHourlySlices(
        dateKey: String,
        startMs: Long,
        endMs: Long,
        totalSliceFgSeconds: Int,
        totalSliceEstReelSeconds: Int,
        totalSliceEstReels: Int,
        hourlyMap: MutableMap<Pair<String, Int>, MutableHourlyAccumulator>
    ) {
        data class HourSlice(val hour: Int, val spanMs: Long)
        val hourSlices = mutableListOf<HourSlice>()
        var cursor = startMs
        val cal = Calendar.getInstance()

        while (cursor < endMs) {
            cal.timeInMillis = cursor
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.HOUR_OF_DAY, 1)
            val nextHourBoundary = cal.timeInMillis
            val sliceEnd = minOf(endMs, nextHourBoundary)
            val spanMs = (sliceEnd - cursor).coerceAtLeast(1L)
            hourSlices.add(HourSlice(hour, spanMs))
            cursor = if (sliceEnd > cursor) sliceEnd else cursor + 1L
        }
        if (hourSlices.isEmpty()) return

        val totalWall = (endMs - startMs).coerceAtLeast(1L).toDouble()
        var remFg = totalSliceFgSeconds
        var remEstSec = totalSliceEstReelSeconds
        var remReels = totalSliceEstReels
        val lastIdx = hourSlices.lastIndex

        hourSlices.forEachIndexed { idx, slice ->
            val ratio = slice.spanMs.toDouble() / totalWall
            val fg = if (idx == lastIdx) remFg else (totalSliceFgSeconds * ratio).roundToInt().coerceIn(0, remFg)
            val estSec = if (idx == lastIdx) remEstSec else (totalSliceEstReelSeconds * ratio).roundToInt().coerceIn(0, remEstSec)
            val reels = if (idx == lastIdx) remReels else (totalSliceEstReels * ratio).roundToInt().coerceIn(0, remReels)
            remFg -= fg
            remEstSec -= estSec
            remReels -= reels

            val acc = hourlyMap.getOrPut(dateKey to slice.hour) { MutableHourlyAccumulator() }
            acc.igSeconds += fg
            acc.estReelSeconds += estSec
            acc.reelsEstimated += reels
        }
    }

    fun estimateReelSeconds(instagramForegroundSeconds: Int): Int {
        if (instagramForegroundSeconds <= 0) return 0
        return (instagramForegroundSeconds * ESTIMATED_REEL_TIME_RATIO)
            .roundToInt()
            .coerceIn(0, instagramForegroundSeconds)
    }

    fun estimateReelCount(instagramForegroundSeconds: Int, estimatedReelSeconds: Int): Int {
        if (instagramForegroundSeconds < MIN_ESTIMATE_FG_SECONDS || estimatedReelSeconds <= 0) {
            return 0
        }
        return (estimatedReelSeconds / ESTIMATED_SECONDS_PER_REEL)
            .roundToInt()
            .coerceAtLeast(1)
    }

    fun classifySessionCategory(durationSeconds: Int): String {
        val minutes = durationSeconds / 60
        return when {
            minutes < 2 -> "Quick peek"
            minutes <= 15 -> "Medium scroll"
            else -> "Deep binge"
        }
    }

    private fun signalPriority(type: UsageSignalType): Int {
        return when (type) {
            UsageSignalType.INSTAGRAM_BACKGROUND -> 0
            UsageSignalType.INSTAGRAM_STOPPED -> 1
            UsageSignalType.SCREEN_NON_INTERACTIVE,
            UsageSignalType.KEYGUARD_SHOWN,
            UsageSignalType.DEVICE_SHUTDOWN -> 2
            UsageSignalType.OTHER_APP_FOREGROUND -> 3
            UsageSignalType.SCREEN_INTERACTIVE -> 4
            UsageSignalType.INSTAGRAM_FOREGROUND -> 5
        }
    }
}
