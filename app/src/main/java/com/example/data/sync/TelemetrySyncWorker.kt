package com.example.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.telemetry.TelemetrySyncOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex

class TelemetrySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = TelemetrySyncRepository.getInstance(applicationContext)
        val syncResult = repository.syncPendingTelemetry()
        return if (syncResult.success) {
            Result.success()
        } else {
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }
}

data class ManualSyncResult(
    val executed: Boolean,
    val success: Boolean,
    val telemetryRefreshed: Boolean,
    val cloudSyncEnqueued: Boolean,
    val message: String,
    val syncOutcome: TelemetrySyncOutcome? = null
)

/**
 * Coordinates manual Sync Cloud triggers so local UsageEvents-to-Room telemetry refresh
 * completes before WorkManager cloud synchronization is enqueued, while preventing
 * overlapping manual sync requests and suppressing false cloud-sync success on refresh failure.
 */
class ManualSyncCoordinator(
    private val manualSyncMutex: Mutex = Mutex()
) {
    suspend fun syncTelemetryThenEnqueueCloud(
        refreshTelemetry: suspend () -> TelemetrySyncOutcome,
        hasPendingUploads: suspend () -> Boolean,
        enqueueCloudSync: () -> Unit
    ): ManualSyncResult {
        if (!manualSyncMutex.tryLock()) {
            return ManualSyncResult(
                executed = false,
                success = false,
                telemetryRefreshed = false,
                cloudSyncEnqueued = false,
                message = "Synchronization already in progress."
            )
        }

        return try {
            val outcome = try {
                refreshTelemetry()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                return ManualSyncResult(
                    executed = true,
                    success = false,
                    telemetryRefreshed = false,
                    cloudSyncEnqueued = false,
                    message = "Telemetry refresh failed: ${t.localizedMessage ?: t::class.simpleName}"
                )
            }

            if (outcome.syncedFromSystem) {
                try {
                    enqueueCloudSync()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    return ManualSyncResult(
                        executed = true,
                        success = false,
                        telemetryRefreshed = true,
                        cloudSyncEnqueued = false,
                        message = "Cloud sync scheduling failed: ${t.localizedMessage ?: t::class.simpleName}",
                        syncOutcome = outcome
                    )
                }
                ManualSyncResult(
                    executed = true,
                    success = true,
                    telemetryRefreshed = true,
                    cloudSyncEnqueued = true,
                    message = "${outcome.message} • Cloud sync queued",
                    syncOutcome = outcome
                )
            } else {
                val pendingExists = try {
                    hasPendingUploads()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }

                if (pendingExists) {
                    try {
                        enqueueCloudSync()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        return ManualSyncResult(
                            executed = true,
                            success = false,
                            telemetryRefreshed = false,
                            cloudSyncEnqueued = false,
                            message = "Cloud sync scheduling failed: ${t.localizedMessage ?: t::class.simpleName}",
                            syncOutcome = outcome
                        )
                    }
                    ManualSyncResult(
                        executed = true,
                        success = true,
                        telemetryRefreshed = false,
                        cloudSyncEnqueued = true,
                        message = "${outcome.message} • Queued pending telemetry backup",
                        syncOutcome = outcome
                    )
                } else {
                    ManualSyncResult(
                        executed = true,
                        success = false,
                        telemetryRefreshed = false,
                        cloudSyncEnqueued = false,
                        message = outcome.message,
                        syncOutcome = outcome
                    )
                }
            }
        } finally {
            manualSyncMutex.unlock()
        }
    }
}

object TelemetrySyncScheduler {
    private const val UNIQUE_SYNC_WORK_NAME = "com.example.sync.TELEMETRY_SYNC_WORK"

    fun enqueueManualSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<TelemetrySyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_SYNC_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun observeSyncWork(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(UNIQUE_SYNC_WORK_NAME)
    }
}
