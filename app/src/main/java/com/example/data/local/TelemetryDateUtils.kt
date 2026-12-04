package com.example.data.local

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object TelemetryDateUtils {
    private const val DATE_KEY_PATTERN = "yyyy-MM-dd"
    private const val DATE_LABEL_PATTERN = "EEE, MMM d"
    private const val FULL_DATE_PATTERN = "EEEE, MMM d"
    private const val FULL_DAY_PATTERN = "EEEE"

    fun todayDateKey(nowMillis: Long = System.currentTimeMillis()): String {
        return dateKeyFromMillis(nowMillis)
    }

    fun dateKeyFromMillis(millis: Long): String {
        return dateKeyFromMillis(millis, TimeZone.getDefault())
    }

    fun dateKeyFromMillis(millis: Long, timeZone: TimeZone): String {
        val sdf = SimpleDateFormat(DATE_KEY_PATTERN, Locale.US).apply {
            this.timeZone = timeZone
        }
        return sdf.format(Date(millis))
    }

    fun hourOfDayFromMillis(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): Int {
        return Calendar.getInstance(timeZone, Locale.US).apply {
            timeInMillis = millis
        }.get(Calendar.HOUR_OF_DAY)
    }

    fun dateKeyDaysAgo(daysAgo: Int, nowMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, -daysAgo)
        }
        return dateKeyFromMillis(cal.timeInMillis)
    }

    fun dayStartMillis(dateKey: String): Long {
        val cal = parseDateKeyToCalendar(dateKey)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun dayEndMillis(dateKey: String): Long {
        val cal = parseDateKeyToCalendar(dateKey)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        return cal.timeInMillis
    }

    fun formatDateLabel(dateKey: String): String {
        val cal = parseDateKeyToCalendar(dateKey)
        return SimpleDateFormat(DATE_LABEL_PATTERN, Locale.US).format(cal.time)
    }

    fun formatFullDateSubtitle(dateKey: String): String {
        val cal = parseDateKeyToCalendar(dateKey)
        return SimpleDateFormat(FULL_DATE_PATTERN, Locale.US).format(cal.time)
    }

    fun fullDayName(dateKey: String): String {
        val cal = parseDateKeyToCalendar(dateKey)
        return SimpleDateFormat(FULL_DAY_PATTERN, Locale.US).format(cal.time)
    }

    fun shortDayLetter(dateKey: String): String {
        val cal = parseDateKeyToCalendar(dateKey)
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "M"
            Calendar.TUESDAY -> "T"
            Calendar.WEDNESDAY -> "W"
            Calendar.THURSDAY -> "T"
            Calendar.FRIDAY -> "F"
            Calendar.SATURDAY -> "S"
            Calendar.SUNDAY -> "S"
            else -> "?"
        }
    }

    fun isWeekend(dateKey: String): Boolean {
        val cal = parseDateKeyToCalendar(dateKey)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        return dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
    }

    fun formatPeakHourLabel(hour: Int): String {
        if (hour !in 0..23) return "--"
        return when {
            hour == 0 -> "12:00 AM"
            hour < 12 -> "$hour:00 AM"
            hour == 12 -> "12:00 PM"
            else -> "${hour - 12}:00 PM"
        }
    }

    fun trailingDateKeys(days: Int, nowMillis: Long = System.currentTimeMillis()): List<String> {
        if (days <= 0) return emptyList()
        return (days - 1 downTo 0).map { offset ->
            dateKeyDaysAgo(offset, nowMillis)
        }
    }

    fun emptyDailyRow(dateKey: String): DailyTelemetryEntity {
        return DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = dayStartMillis(dateKey),
            dateLabel = formatDateLabel(dateKey),
            shortDay = shortDayLetter(dateKey),
            fullDayName = fullDayName(dateKey),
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

    private fun parseDateKeyToCalendar(dateKey: String): Calendar {
        val sdf = SimpleDateFormat(DATE_KEY_PATTERN, Locale.US).apply {
            isLenient = false
        }
        val parsed = runCatching { sdf.parse(dateKey) }.getOrNull() ?: Date()
        return Calendar.getInstance().apply { time = parsed }
    }
}
