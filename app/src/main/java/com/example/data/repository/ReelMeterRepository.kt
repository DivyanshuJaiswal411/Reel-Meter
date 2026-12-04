package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.notifications.ReelMeterNotificationManager
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.TelemetrySyncOutcome
import com.example.data.telemetry.TrackingEngineState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Calendar
import java.util.UUID

@Serializable
data class TelemetryExportPayload(
    val exportedAtMillis: Long,
    val userName: String,
    val userHandle: String,
    val dailyQuotaReels: Int,
    val dailyTelemetry: List<ExportDailyRow>,
    val hourlyBreakdown: List<ExportHourlyRow>
)

@Serializable
data class ExportDailyRow(
    val dateKey: String,
    val dateLabel: String,
    val fullDayName: String,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int,
    val accuracyTier: String,
    val sessionsCount: Int
)

@Serializable
data class ExportHourlyRow(
    val dateKey: String,
    val hour: Int,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int
)

object TelemetryAggregation {
    private val prettyExportJson = Json { prettyPrint = true }

    fun buildTrailingCalendarWindow(
        days: Int,
        storedRows: List<DailyTelemetryEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<DailyTelemetryEntity> {
        val byKey = storedRows.associateBy { it.dateKey }
        return TelemetryDateUtils.trailingDateKeys(days, nowMillis).map { key ->
            byKey[key] ?: TelemetryDateUtils.emptyDailyRow(key)
        }
    }

    fun aggregateHourlyAcrossDays(rows: List<HourlyUsageEntity>): List<HourlyUsageEntity> {
        val grouped = rows.groupBy { it.hour }
        return (0..23).map { hour ->
            val bucket = grouped[hour].orEmpty()
            HourlyUsageEntity(
                dateKey = "aggregate",
                hour = hour,
                instagramForegroundSeconds = bucket.sumOf { it.instagramForegroundSeconds },
                estimatedReelSeconds = bucket.sumOf { it.estimatedReelSeconds },
                reelsDetected = bucket.sumOf { it.reelsDetected },
                reelsEstimated = bucket.sumOf { it.reelsEstimated },
                updatedAtMillis = bucket.maxOfOrNull { it.updatedAtMillis } ?: 0L,
                syncState = SyncStatus.SYNCED.name
            )
        }
    }

    fun buildJsonExportString(
        prefs: UserPreferences,
        daily: List<DailyTelemetryEntity>,
        hourly: List<HourlyUsageEntity>,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val payload = TelemetryExportPayload(
            exportedAtMillis = exportedAtMillis,
            userName = prefs.userName,
            userHandle = prefs.userHandle,
            dailyQuotaReels = prefs.dailyReelQuota,
            dailyTelemetry = daily.map {
                ExportDailyRow(
                    dateKey = it.dateKey,
                    dateLabel = it.dateLabel,
                    fullDayName = it.fullDayName,
                    instagramForegroundSeconds = it.instagramForegroundSeconds,
                    estimatedReelSeconds = it.estimatedReelSeconds,
                    reelsDetected = it.reelsDetected,
                    reelsEstimated = it.reelsEstimated,
                    accuracyTier = it.accuracyTier,
                    sessionsCount = it.sessionsCount
                )
            },
            hourlyBreakdown = hourly.map {
                ExportHourlyRow(
                    dateKey = it.dateKey,
                    hour = it.hour,
                    instagramForegroundSeconds = it.instagramForegroundSeconds,
                    estimatedReelSeconds = it.estimatedReelSeconds,
                    reelsDetected = it.reelsDetected,
                    reelsEstimated = it.reelsEstimated
                )
            }
        )
        return prettyExportJson.encodeToString(payload)
    }

    fun buildCsvExportString(daily: List<DailyTelemetryEntity>): String {
        return buildString {
            appendLine("DateKey,Date,Day,InstagramForegroundSec,EstimatedReelSec,ReelsDetected,ReelsEstimated,AccuracyTier,Sessions,LongestSessionSec")
            daily.forEach { row ->
                appendLine(
                    "${row.dateKey},\"${row.dateLabel}\",${row.fullDayName},${row.instagramForegroundSeconds},${row.estimatedReelSeconds},${row.reelsDetected},${row.reelsEstimated},${row.accuracyTier},${row.sessionsCount},${row.longestSessionSeconds}"
                )
            }
        }
    }
}

class ReelMeterRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = ReelMeterDatabase.getInstance(appContext)
    private val dao = database.telemetryDao()
    val preferences = UserPreferencesRepository(appContext)
    val trackingEngine: ReelTrackingEngine = ReelTrackingEngine.getInstance(appContext)
    val trackingState: StateFlow<TrackingEngineState> = trackingEngine.state

    private val _lastSyncLabel = MutableStateFlow("Not synced")
    val lastSyncLabel: StateFlow<String> = _lastSyncLabel.asStateFlow()

    private val activeDateKeyFlow = MutableStateFlow(TelemetryDateUtils.todayDateKey())

    fun observeTodayTelemetry(): Flow<DailyTelemetryEntity?> {
        return combine(
            dao.observeAllDaily(),
            trackingState,
            activeDateKeyFlow
        ) { rows, _, _ ->
            val currentTodayKey = TelemetryDateUtils.todayDateKey()
            rows.firstOrNull { it.dateKey == currentTodayKey }
        }.distinctUntilChanged()
    }

    val allDailyTelemetry: Flow<List<DailyTelemetryEntity>> = dao.observeAllDaily()

    val recentFourteenDaysWindow: Flow<List<DailyTelemetryEntity>> = dao.observeAllDaily().map { rows ->
        TelemetryAggregation.buildTrailingCalendarWindow(days = 14, storedRows = rows)
    }

    val allHourlyUsage: Flow<List<HourlyUsageEntity>> = dao.observeAllHourly()

    val scrollSessions: Flow<List<ScrollSessionEntity>> = dao.observeActiveSessions()

    suspend fun refreshTrackingStatus(): TrackingEngineState {
        activeDateKeyFlow.value = TelemetryDateUtils.todayDateKey()
        return trackingEngine.refreshStatus()
    }

    suspend fun syncLiveTelemetry(): TelemetrySyncOutcome {
        activeDateKeyFlow.value = TelemetryDateUtils.todayDateKey()
        val outcome = trackingEngine.syncUsageEvents()
        _lastSyncLabel.value = if (outcome.syncedFromSystem) "Just now" else outcome.trackingStatus.label
        return outcome
    }

    suspend fun setTrackingPaused(paused: Boolean) {
        activeDateKeyFlow.value = TelemetryDateUtils.todayDateKey()
        trackingEngine.setTrackingPaused(paused)
    }

    suspend fun logQuickSession(reels: Int = 5, minutes: Int = 4) {
        val now = System.currentTimeMillis()
        val todayKey = TelemetryDateUtils.dateKeyFromMillis(now)
        activeDateKeyFlow.value = todayKey
        val currentHour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        val addedSeconds = minutes * 60
        val category = when {
            minutes < 2 -> "Quick peek"
            minutes <= 15 -> "Medium scroll"
            else -> "Deep binge"
        }

        database.withTransaction {
            val existingDaily = dao.getDailyByKeyOnce(todayKey) ?: TelemetryDateUtils.emptyDailyRow(todayKey)
            val nextLongest = maxOf(existingDaily.longestSessionSeconds, addedSeconds)
            val nextPeakHour = if (addedSeconds >= existingDaily.longestSessionSeconds) currentHour else existingDaily.peakHour
            val nextPeakLabel = if (nextPeakHour >= 0) TelemetryDateUtils.formatPeakHourLabel(nextPeakHour) else "--"

            dao.upsertDaily(
                existingDaily.copy(
                    instagramForegroundSeconds = existingDaily.instagramForegroundSeconds + addedSeconds,
                    estimatedReelSeconds = existingDaily.estimatedReelSeconds + addedSeconds,
                    reelsDetected = existingDaily.reelsDetected + reels,
                    accuracyTier = if (existingDaily.reelsEstimated > 0 || existingDaily.reelsDetected > 0) {
                        existingDaily.accuracyTier
                    } else {
                        TelemetryAccuracyTier.MANUAL_LOG.name
                    },
                    detectionConfidencePercent = if (existingDaily.reelsEstimated == 0 && existingDaily.detectionConfidencePercent == 0) {
                        100
                    } else {
                        existingDaily.detectionConfidencePercent
                    },
                    sessionsCount = existingDaily.sessionsCount + 1,
                    longestSessionSeconds = nextLongest,
                    peakHour = nextPeakHour,
                    peakTimeLabel = nextPeakLabel,
                    syncState = SyncStatus.PENDING_UPLOAD.name,
                    updatedAtMillis = now
                )
            )

            val existingHour = dao.getHourlyRowOnce(todayKey, currentHour)
            dao.upsertHourly(
                HourlyUsageEntity(
                    dateKey = todayKey,
                    hour = currentHour,
                    instagramForegroundSeconds = (existingHour?.instagramForegroundSeconds ?: 0) + addedSeconds,
                    estimatedReelSeconds = (existingHour?.estimatedReelSeconds ?: 0) + addedSeconds,
                    reelsDetected = (existingHour?.reelsDetected ?: 0) + reels,
                    reelsEstimated = existingHour?.reelsEstimated ?: 0,
                    updatedAtMillis = now,
                    syncState = SyncStatus.PENDING_UPLOAD.name
                )
            )

            dao.upsertSession(
                ScrollSessionEntity(
                    sessionId = "manual_${todayKey}_${UUID.randomUUID()}",
                    dateKey = todayKey,
                    startTimeMillis = now - addedSeconds * 1000L,
                    endTimeMillis = now,
                    instagramForegroundSeconds = addedSeconds,
                    estimatedReelSeconds = addedSeconds,
                    reelsDetected = reels,
                    reelsEstimated = 0,
                    accuracyTier = TelemetryAccuracyTier.MANUAL_LOG.name,
                    source = "MANUAL_CHECK_IN",
                    category = category,
                    syncState = SyncStatus.PENDING_UPLOAD.name,
                    updatedAtMillis = now
                )
            )
        }

        trackingEngine.recordManualCheckIn(
            dateKey = todayKey,
            addedSeconds = addedSeconds,
            addedReels = reels
        )
        runCatching {
            ReelMeterNotificationManager.evaluateAndNotify(appContext, now)
        }
    }

    suspend fun buildJsonExport(): String {
        val prefs = preferences.preferencesFlow.first()
        val daily = dao.getAllDailyOnce()
        val hourly = dao.observeAllHourly().first()
        return TelemetryAggregation.buildJsonExportString(prefs, daily, hourly)
    }

    suspend fun buildCsvExport(): String {
        val daily = dao.getAllDailyOnce()
        return TelemetryAggregation.buildCsvExportString(daily)
    }

    suspend fun clearAllLocalTelemetry() {
        database.withTransaction {
            dao.clearDaily()
            dao.clearHourly()
            dao.clearSessions()
            dao.clearCheckpoint()
        }
        activeDateKeyFlow.value = TelemetryDateUtils.todayDateKey()
        trackingEngine.resetTrackingState()
        _lastSyncLabel.value = "Cleared"
    }

    suspend fun hasPendingCloudUploads(): Boolean {
        return dao.getPendingDaily().isNotEmpty() || dao.getPendingSessions().isNotEmpty()
    }

    suspend fun syncTelemetryToCloud(): com.example.data.sync.SyncResult {
        return com.example.data.sync.TelemetrySyncRepository.getInstance(appContext).syncPendingTelemetry()
    }

    companion object {
        @Volatile
        private var INSTANCE: ReelMeterRepository? = null

        fun getInstance(context: Context): ReelMeterRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReelMeterRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
