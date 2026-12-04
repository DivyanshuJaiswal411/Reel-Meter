package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TelemetryAccuracyTier(val label: String, val isEstimatedOnly: Boolean) {
    SIGNAL_ASSISTED("Accessibility-Assisted Estimate", isEstimatedOnly = true),
    USAGE_ESTIMATE("Usage-Based Estimate", isEstimatedOnly = true),
    MANUAL_LOG("Manual Check-In", isEstimatedOnly = false),
    UNAVAILABLE("Permission Unavailable", isEstimatedOnly = true);

    companion object {
        fun fromRaw(raw: String?): TelemetryAccuracyTier {
            return entries.firstOrNull { it.name == raw } ?: USAGE_ESTIMATE
        }
    }
}

enum class SyncStatus {
    PENDING_UPLOAD,
    SYNCED,
    PENDING_DELETE;

    companion object {
        fun fromRaw(raw: String?): SyncStatus {
            return entries.firstOrNull { it.name == raw } ?: PENDING_UPLOAD
        }
    }
}

@Entity(tableName = "daily_telemetry")
data class DailyTelemetryEntity(
    @PrimaryKey val dateKey: String, // ISO yyyy-MM-dd
    val dayEpochMillis: Long,
    val dateLabel: String,
    val shortDay: String,
    val fullDayName: String,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int,
    val accuracyTier: String = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
    val sessionsCount: Int = 0,
    val longestSessionSeconds: Int = 0,
    val peakHour: Int = -1,
    val peakTimeLabel: String = "--",
    val lastProcessedEventMillis: Long = 0L,
    val accessibilityEstimatedReels: Int = 0,
    val detectionConfidencePercent: Int = 0,
    val suppressedScrollEvents: Int = 0,
    val syncState: String = SyncStatus.PENDING_UPLOAD.name,
    val lastSyncedAtMillis: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "hourly_usage",
    primaryKeys = ["dateKey", "hour"]
)
data class HourlyUsageEntity(
    val dateKey: String, // ISO yyyy-MM-dd
    val hour: Int,       // 0..23
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val syncState: String = SyncStatus.PENDING_UPLOAD.name
)

@Entity(tableName = "scroll_sessions")
data class ScrollSessionEntity(
    @PrimaryKey val sessionId: String,
    val dateKey: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val instagramForegroundSeconds: Int,
    val estimatedReelSeconds: Int,
    val reelsDetected: Int,
    val reelsEstimated: Int,
    val accuracyTier: String = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
    val source: String = "USAGE_EVENTS", // USAGE_EVENTS | ACCESSIBILITY_SIGNAL | MANUAL_CHECK_IN
    val category: String,                // Quick peek | Medium scroll | Deep binge
    val syncState: String = SyncStatus.PENDING_UPLOAD.name,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Entity(tableName = "telemetry_checkpoint")
data class TelemetryCheckpointEntity(
    @PrimaryKey val id: String = "primary",
    val lastProcessedUsageEventMillis: Long = 0L,
    val lastCloudSyncMillis: Long? = null,
    val lastSyncStatus: String = "IDLE",
    val lastSyncError: String? = null
)

fun DailyTelemetryEntity.effectiveReelCount(): Int {
    return if (reelsDetected > 0) maxOf(reelsDetected, reelsEstimated) else reelsEstimated
}

fun DailyTelemetryEntity.effectiveInstagramMinutes(): Int {
    return instagramForegroundSeconds / 60
}

fun DailyTelemetryEntity.estimatedReelMinutes(): Int {
    return estimatedReelSeconds / 60
}

fun DailyTelemetryEntity.resolvedAccuracyTier(): TelemetryAccuracyTier {
    return TelemetryAccuracyTier.fromRaw(accuracyTier)
}

fun HourlyUsageEntity.effectiveReelCount(): Int {
    return if (reelsDetected > 0) maxOf(reelsDetected, reelsEstimated) else reelsEstimated
}

fun HourlyUsageEntity.effectiveMinutesSpent(): Int {
    return instagramForegroundSeconds / 60
}

fun ScrollSessionEntity.effectiveReelCount(): Int {
    return if (reelsDetected > 0) maxOf(reelsDetected, reelsEstimated) else reelsEstimated
}

fun ScrollSessionEntity.durationMinutes(): Int {
    return (instagramForegroundSeconds / 60).coerceAtLeast(if (instagramForegroundSeconds > 0) 1 else 0)
}
