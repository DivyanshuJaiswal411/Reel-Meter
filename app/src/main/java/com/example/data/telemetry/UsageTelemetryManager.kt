package com.example.data.telemetry

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/**
 * Android system bridge for querying UsageEvents, PackageManager (Instagram installation),
 * and PowerManager interactive state across Android API 24-36.
 */
class UsageTelemetryManager(private val context: Context) {

    fun isInstagramInstalled(): Boolean {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    INSTAGRAM_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(INSTAGRAM_PACKAGE, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun isScreenInteractive(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return powerManager?.isInteractive ?: true
    }

    fun queryUsageEvents(startTimeMillis: Long, endTimeMillis: Long): List<RawUsageSignal> {
        if (!PermissionStatusHelper.hasUsageAccess(context)) return emptyList()
        if (endTimeMillis <= startTimeMillis) return emptyList()

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()

        val events = runCatching {
            usageStatsManager.queryEvents(startTimeMillis, endTimeMillis)
        }.getOrNull() ?: return emptyList()

        val signals = mutableListOf<RawUsageSignal>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) break
            val mappedType = mapEventType(event.eventType, event.packageName) ?: continue
            signals.add(
                RawUsageSignal(
                    packageName = event.packageName.orEmpty(),
                    className = event.className,
                    signalType = mappedType,
                    timestampMillis = event.timeStamp
                )
            )
        }
        return signals
    }

    /**
     * Defensive aggregate fallback ONLY used when UsageEvents yields zero foreground intervals
     * on devices/ROMs where UsageEvents buffer was cleared early.
     */
    fun queryDailyAggregateInstagramSeconds(dayStartMillis: Long, endTimeMillis: Long): Int {
        if (!PermissionStatusHelper.hasUsageAccess(context)) return 0
        if (endTimeMillis <= dayStartMillis) return 0

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return 0

        val stats = runCatching {
            usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                dayStartMillis,
                endTimeMillis
            )
        }.getOrNull().orEmpty()

        val todayBucket = stats
            .filter {
                it.packageName == INSTAGRAM_PACKAGE &&
                    it.totalTimeInForeground > 0L &&
                    it.lastTimeStamp > dayStartMillis
            }
            .maxByOrNull { it.lastTimeStamp }

        val instagramForegroundMs = todayBucket?.totalTimeInForeground ?: 0L

        return (instagramForegroundMs / 1000L).toInt().coerceAtLeast(0)
    }

    private fun mapEventType(eventType: Int, packageName: String?): UsageSignalType? {
        return when (eventType) {
            EVENT_ACTIVITY_RESUMED -> {
                if (packageName == INSTAGRAM_PACKAGE) {
                    UsageSignalType.INSTAGRAM_FOREGROUND
                } else {
                    UsageSignalType.OTHER_APP_FOREGROUND
                }
            }
            EVENT_ACTIVITY_PAUSED -> {
                if (packageName == INSTAGRAM_PACKAGE) UsageSignalType.INSTAGRAM_BACKGROUND else null
            }
            EVENT_ACTIVITY_STOPPED -> {
                if (packageName == INSTAGRAM_PACKAGE) UsageSignalType.INSTAGRAM_STOPPED else null
            }
            EVENT_SCREEN_INTERACTIVE -> UsageSignalType.SCREEN_INTERACTIVE
            EVENT_SCREEN_NON_INTERACTIVE -> UsageSignalType.SCREEN_NON_INTERACTIVE
            EVENT_KEYGUARD_SHOWN -> UsageSignalType.KEYGUARD_SHOWN
            EVENT_DEVICE_SHUTDOWN -> UsageSignalType.DEVICE_SHUTDOWN
            else -> null
        }
    }

    companion object {
        const val INSTAGRAM_PACKAGE = "com.instagram.android"

        // Stable UsageEvents.Event integer constants across API 24-36
        // Avoids NewApi warnings on minSdk 24 while supporting API 29+ ACTIVITY_STOPPED & API 26+ DEVICE_SHUTDOWN.
        private const val EVENT_ACTIVITY_RESUMED = 1       // == MOVE_TO_FOREGROUND
        private const val EVENT_ACTIVITY_PAUSED = 2        // == MOVE_TO_BACKGROUND
        private const val EVENT_SCREEN_INTERACTIVE = 15
        private const val EVENT_SCREEN_NON_INTERACTIVE = 16
        private const val EVENT_KEYGUARD_SHOWN = 17
        private const val EVENT_ACTIVITY_STOPPED = 23
        private const val EVENT_DEVICE_SHUTDOWN = 26
    }
}
