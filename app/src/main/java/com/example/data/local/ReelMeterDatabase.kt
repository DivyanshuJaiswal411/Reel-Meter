package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DailyTelemetryEntity::class,
        HourlyUsageEntity::class,
        ScrollSessionEntity::class,
        TelemetryCheckpointEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ReelMeterDatabase : RoomDatabase() {
    abstract fun telemetryDao(): ReelTelemetryDao

    companion object {
        @Volatile
        private var INSTANCE: ReelMeterDatabase? = null

        /**
         * Migrates v1 (prototype seeded Oct 18-24 schema) to v2 (ISO dateKey,
         * signal-vs-estimate separation, and sync metadata) without preserving
         * hardcoded prototype mock rows.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS daily_telemetry")
                db.execSQL("DROP TABLE IF EXISTS hourly_usage")
                db.execSQL("DROP TABLE IF EXISTS scroll_sessions")
                db.execSQL("DROP TABLE IF EXISTS telemetry_checkpoint")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_telemetry` (
                        `dateKey` TEXT NOT NULL,
                        `dayEpochMillis` INTEGER NOT NULL,
                        `dateLabel` TEXT NOT NULL,
                        `shortDay` TEXT NOT NULL,
                        `fullDayName` TEXT NOT NULL,
                        `instagramForegroundSeconds` INTEGER NOT NULL,
                        `estimatedReelSeconds` INTEGER NOT NULL,
                        `reelsDetected` INTEGER NOT NULL,
                        `reelsEstimated` INTEGER NOT NULL,
                        `accuracyTier` TEXT NOT NULL,
                        `sessionsCount` INTEGER NOT NULL,
                        `longestSessionSeconds` INTEGER NOT NULL,
                        `peakHour` INTEGER NOT NULL,
                        `peakTimeLabel` TEXT NOT NULL,
                        `lastProcessedEventMillis` INTEGER NOT NULL,
                        `syncState` TEXT NOT NULL,
                        `lastSyncedAtMillis` INTEGER,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`dateKey`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `hourly_usage` (
                        `dateKey` TEXT NOT NULL,
                        `hour` INTEGER NOT NULL,
                        `instagramForegroundSeconds` INTEGER NOT NULL,
                        `estimatedReelSeconds` INTEGER NOT NULL,
                        `reelsDetected` INTEGER NOT NULL,
                        `reelsEstimated` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `syncState` TEXT NOT NULL,
                        PRIMARY KEY(`dateKey`, `hour`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scroll_sessions` (
                        `sessionId` TEXT NOT NULL,
                        `dateKey` TEXT NOT NULL,
                        `startTimeMillis` INTEGER NOT NULL,
                        `endTimeMillis` INTEGER NOT NULL,
                        `instagramForegroundSeconds` INTEGER NOT NULL,
                        `estimatedReelSeconds` INTEGER NOT NULL,
                        `reelsDetected` INTEGER NOT NULL,
                        `reelsEstimated` INTEGER NOT NULL,
                        `accuracyTier` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `syncState` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `telemetry_checkpoint` (
                        `id` TEXT NOT NULL,
                        `lastProcessedUsageEventMillis` INTEGER NOT NULL,
                        `lastCloudSyncMillis` INTEGER,
                        `lastSyncStatus` TEXT NOT NULL,
                        `lastSyncError` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Migrates v2 to v3 (Stage 7 detection confidence and noise-suppression metadata)
         * while preserving all existing daily, hourly, session, and checkpoint telemetry.
         * Never promotes historical estimated counts into verified reelsDetected.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `daily_telemetry` ADD COLUMN `accessibilityEstimatedReels` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `daily_telemetry` ADD COLUMN `detectionConfidencePercent` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `daily_telemetry` ADD COLUMN `suppressedScrollEvents` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): ReelMeterDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): ReelMeterDatabase {
            return Room.databaseBuilder(
                context,
                ReelMeterDatabase::class.java,
                "reelmeter_telemetry.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}
