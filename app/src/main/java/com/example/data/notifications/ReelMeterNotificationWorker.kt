package com.example.data.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.ReelTrackingEngine
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit

/**
 * Low-frequency background worker (30m cadence, battery-not-low constraint) that refreshes
 * UsageEvents/Room telemetry when authorized and evaluates Stage 8 quota/mindful alerts
 * even if the UI or Reel Island overlay service is not active.
 *
 * Uses zero network constraints and stays independent from Stage 6 TelemetrySyncWorker.
 */
class ReelMeterNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val engine = ReelTrackingEngine.getInstance(applicationContext)
        val refreshed = engine.refreshStatus()
        if (refreshed.usageAccessGranted && refreshed.isInstagramInstalled && !refreshed.isTrackingPaused) {
            runCatching { engine.syncUsageEvents() }
        }
        ReelMeterNotificationManager.evaluateAndNotify(applicationContext)
        return Result.success()
    }
}

object NotificationScheduler {
    const val UNIQUE_MONITOR_WORK_NAME = "com.example.notifications.MINDFUL_USAGE_MONITOR_WORK"
    const val MONITOR_INTERVAL_MINUTES = 30L

    fun syncMonitoringSchedule(
        context: Context,
        prefs: UserPreferences,
        hasNotificationPermission: Boolean = PermissionStatusHelper.hasNotificationPermission(context)
    ) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val shouldSchedule = prefs.notificationsEnabled &&
            (prefs.quotaAlertsEnabled || prefs.mindfulRemindersEnabled) &&
            hasNotificationPermission &&
            !prefs.trackingPaused

        if (!shouldSchedule) {
            workManager.cancelUniqueWork(UNIQUE_MONITOR_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<ReelMeterNotificationWorker>(
            MONITOR_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_MONITOR_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun observeMonitorWork(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(UNIQUE_MONITOR_WORK_NAME)
    }
}
