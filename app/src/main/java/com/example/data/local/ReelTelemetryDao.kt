package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReelTelemetryDao {
    @Query("SELECT * FROM daily_telemetry WHERE dateKey = :dateKey LIMIT 1")
    fun observeDailyByKey(dateKey: String): Flow<DailyTelemetryEntity?>

    @Query("SELECT * FROM daily_telemetry WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getDailyByKeyOnce(dateKey: String): DailyTelemetryEntity?

    @Query("SELECT * FROM daily_telemetry WHERE dayEpochMillis BETWEEN :startEpochMillis AND :endEpochMillis ORDER BY dayEpochMillis ASC")
    fun observeDailyRange(startEpochMillis: Long, endEpochMillis: Long): Flow<List<DailyTelemetryEntity>>

    @Query("SELECT * FROM daily_telemetry WHERE dayEpochMillis BETWEEN :startEpochMillis AND :endEpochMillis ORDER BY dayEpochMillis ASC")
    suspend fun getDailyRangeOnce(startEpochMillis: Long, endEpochMillis: Long): List<DailyTelemetryEntity>

    @Query("SELECT * FROM daily_telemetry ORDER BY dayEpochMillis ASC")
    fun observeAllDaily(): Flow<List<DailyTelemetryEntity>>

    @Query("SELECT * FROM daily_telemetry ORDER BY dayEpochMillis ASC")
    suspend fun getAllDailyOnce(): List<DailyTelemetryEntity>

    @Query("SELECT * FROM hourly_usage WHERE dateKey BETWEEN :startDateKey AND :endDateKey ORDER BY dateKey ASC, hour ASC")
    fun observeHourlyRange(startDateKey: String, endDateKey: String): Flow<List<HourlyUsageEntity>>

    @Query("SELECT * FROM hourly_usage ORDER BY dateKey ASC, hour ASC")
    fun observeAllHourly(): Flow<List<HourlyUsageEntity>>

    @Query("SELECT * FROM hourly_usage WHERE dateKey = :dateKey AND hour = :hour LIMIT 1")
    suspend fun getHourlyRowOnce(dateKey: String, hour: Int): HourlyUsageEntity?

    @Query("SELECT * FROM hourly_usage WHERE dateKey = :dateKey ORDER BY hour ASC")
    suspend fun getHourlyForDateOnce(dateKey: String): List<HourlyUsageEntity>

    @Query("SELECT * FROM scroll_sessions WHERE deleted = 0 ORDER BY startTimeMillis DESC")
    fun observeActiveSessions(): Flow<List<ScrollSessionEntity>>

    @Query("SELECT * FROM scroll_sessions WHERE deleted = 0 AND startTimeMillis BETWEEN :startMillis AND :endMillis ORDER BY startTimeMillis DESC")
    fun observeSessionsInWindow(startMillis: Long, endMillis: Long): Flow<List<ScrollSessionEntity>>

    @Query("SELECT * FROM telemetry_checkpoint WHERE id = 'primary' LIMIT 1")
    fun observeCheckpoint(): Flow<TelemetryCheckpointEntity?>

    @Query("SELECT * FROM telemetry_checkpoint WHERE id = 'primary' LIMIT 1")
    suspend fun getCheckpointOnce(): TelemetryCheckpointEntity?

    @Query("SELECT * FROM daily_telemetry WHERE syncState != 'SYNCED'")
    suspend fun getPendingDaily(): List<DailyTelemetryEntity>

    @Query("SELECT * FROM scroll_sessions WHERE syncState != 'SYNCED'")
    suspend fun getPendingSessions(): List<ScrollSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDaily(item: DailyTelemetryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyAll(items: List<DailyTelemetryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourly(item: HourlyUsageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyAll(items: List<HourlyUsageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(item: ScrollSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessions(items: List<ScrollSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(checkpoint: TelemetryCheckpointEntity)

    @Query("UPDATE daily_telemetry SET syncState = :syncState, lastSyncedAtMillis = :syncedAt WHERE dateKey = :dateKey")
    suspend fun updateDailySyncState(dateKey: String, syncState: String, syncedAt: Long?)

    @Query("UPDATE daily_telemetry SET syncState = :syncState, lastSyncedAtMillis = :syncedAt WHERE dateKey = :dateKey AND updatedAtMillis <= :expectedUpdatedAtMillis")
    suspend fun updateDailySyncStateIfUnmodified(
        dateKey: String,
        syncState: String,
        syncedAt: Long?,
        expectedUpdatedAtMillis: Long
    )

    @Query("UPDATE scroll_sessions SET syncState = :syncState WHERE sessionId = :sessionId")
    suspend fun updateSessionSyncState(sessionId: String, syncState: String)

    @Query("UPDATE scroll_sessions SET syncState = :syncState WHERE sessionId = :sessionId AND updatedAtMillis <= :expectedUpdatedAtMillis")
    suspend fun updateSessionSyncStateIfUnmodified(
        sessionId: String,
        syncState: String,
        expectedUpdatedAtMillis: Long
    )

    @Query("DELETE FROM daily_telemetry")
    suspend fun clearDaily()

    @Query("DELETE FROM hourly_usage")
    suspend fun clearHourly()

    @Query("DELETE FROM scroll_sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM telemetry_checkpoint")
    suspend fun clearCheckpoint()
}
