package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

private val Context.syncDataStore by preferencesDataStore(name = "reelmeter_sync_prefs")

object DeviceIdManager {
    private val DEVICE_ID_KEY = stringPreferencesKey("persistent_device_uuid")
    private val idMutex = Mutex()

    suspend fun getOrCreateDeviceId(context: Context): String = idMutex.withLock {
        val appContext = context.applicationContext
        val preferences = appContext.syncDataStore.data.first()
        val existing = preferences[DEVICE_ID_KEY]
        if (!existing.isNullOrBlank()) {
            return@withLock existing
        }

        // Generate a stable, non-sensitive random UUID persisted locally across restarts.
        // Avoids hardware identifiers (IMEI, advertising ID, serial number) entirely.
        val generated = "dev_" + UUID.randomUUID().toString()
        appContext.syncDataStore.edit { prefsMap ->
            prefsMap[DEVICE_ID_KEY] = generated
        }
        return@withLock generated
    }
}

interface DeviceTelemetryRemoteDataSource {
    suspend fun uploadDailyTelemetry(uid: String, deviceId: String, item: DailyTelemetryEntity): Result<Unit>
    suspend fun uploadScrollSession(uid: String, deviceId: String, item: ScrollSessionEntity): Result<Unit>
}

class DeviceScopedFirestoreDataSource(
    private val db: FirebaseFirestore
) : DeviceTelemetryRemoteDataSource {
    private fun deviceDailyCol(uid: String, deviceId: String) =
        db.collection("users").document(uid).collection("devices").document(deviceId).collection("daily_stats")

    private fun deviceSessionsCol(uid: String, deviceId: String) =
        db.collection("users").document(uid).collection("devices").document(deviceId).collection("sessions")

    override suspend fun uploadDailyTelemetry(uid: String, deviceId: String, item: DailyTelemetryEntity): Result<Unit> {
        return try {
            val docRef = deviceDailyCol(uid, deviceId).document(item.dateKey)
            val data = linkedMapOf<String, Any>(
                "userId" to uid,
                "deviceId" to deviceId,
                "dateKey" to item.dateKey,
                "dayEpochMillis" to item.dayEpochMillis,
                "instagramForegroundSeconds" to item.instagramForegroundSeconds.toLong(),
                "estimatedReelSeconds" to item.estimatedReelSeconds.toLong(),
                "reelsDetected" to item.reelsDetected.toLong(),
                "reelsEstimated" to item.reelsEstimated.toLong(),
                "accuracyTier" to item.accuracyTier,
                "sessionsCount" to item.sessionsCount.toLong(),
                "longestSessionSeconds" to item.longestSessionSeconds.toLong(),
                "peakHour" to item.peakHour.toLong(),
                "clientUpdatedAtMillis" to item.updatedAtMillis,
                "schemaVersion" to 2,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(data, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun uploadScrollSession(uid: String, deviceId: String, item: ScrollSessionEntity): Result<Unit> {
        return try {
            val docRef = deviceSessionsCol(uid, deviceId).document(item.sessionId)
            val data = linkedMapOf<String, Any>(
                "userId" to uid,
                "deviceId" to deviceId,
                "sessionId" to item.sessionId,
                "dateKey" to item.dateKey,
                "startTimeMillis" to item.startTimeMillis,
                "endTimeMillis" to item.endTimeMillis,
                "instagramForegroundSeconds" to item.instagramForegroundSeconds.toLong(),
                "estimatedReelSeconds" to item.estimatedReelSeconds.toLong(),
                "reelsDetected" to item.reelsDetected.toLong(),
                "reelsEstimated" to item.reelsEstimated.toLong(),
                "accuracyTier" to item.accuracyTier,
                "source" to item.source,
                "category" to item.category,
                "deleted" to item.deleted,
                "clientUpdatedAtMillis" to item.updatedAtMillis,
                "schemaVersion" to 2,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(data, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

data class SyncResult(
    val success: Boolean,
    val uploadedDailyCount: Int,
    val uploadedSessionCount: Int,
    val error: Throwable? = null,
    val message: String
)

/**
 * Robust synchronization coordinator implementing:
 * - Device-scoped Firestore backup path: users/{uid}/devices/{deviceId}/daily_stats/{dateKey}
 * - Process-wide singleton Mutex concurrency locking to prevent overlapping uploads.
 * - Immutable UID capture per transaction to guarantee safe account switching / sign-out mid-sync.
 * - Partial batch recovery: confirmed records are marked SYNCED only if unmodified in Room during upload;
 *   failed records remain PENDING_UPLOAD.
 * - Documented conflict policy: Cloud Firestore acts as a reliable per-device and account backup store;
 *   local Room telemetry is the single source of truth.
 */
class TelemetrySyncRepository internal constructor(
    context: Context,
    private val authUidProvider: () -> String?,
    private val deviceIdProvider: suspend () -> String,
    private val remoteDataSourceProvider: () -> DeviceTelemetryRemoteDataSource?
) {
    private val appContext = context.applicationContext
    private val dao = ReelMeterDatabase.getInstance(appContext).telemetryDao()
    private val syncMutex = Mutex()

    suspend fun syncPendingTelemetry(): SyncResult = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val initialUid = authUidProvider()
            if (initialUid.isNullOrBlank()) {
                return@withContext SyncResult(
                    success = false,
                    uploadedDailyCount = 0,
                    uploadedSessionCount = 0,
                    message = "Not signed in. Local telemetry remains saved on-device."
                )
            }

            // Immutable UID capture to abort immediately if user signs out or switches during execution
            val lockedUid = initialUid
            val deviceId = deviceIdProvider()

            val dataSource = remoteDataSourceProvider() ?: return@withContext SyncResult(
                success = false,
                uploadedDailyCount = 0,
                uploadedSessionCount = 0,
                message = "Firestore datasource uninitialized."
            )

            val pendingDaily = dao.getPendingDaily()
            val pendingSessions = dao.getPendingSessions()

            if (pendingDaily.isEmpty() && pendingSessions.isEmpty()) {
                return@withContext SyncResult(
                    success = true,
                    uploadedDailyCount = 0,
                    uploadedSessionCount = 0,
                    message = "All telemetry records already synchronized with Firestore."
                )
            }

            var uploadedDaily = 0
            var uploadedSessions = 0
            val now = System.currentTimeMillis()

            try {
                for (daily in pendingDaily) {
                    // Verify auth state has not changed mid-loop
                    val activeUid = authUidProvider()
                    if (activeUid == null || activeUid != lockedUid) {
                        return@withContext SyncResult(
                            success = false,
                            uploadedDailyCount = uploadedDaily,
                            uploadedSessionCount = uploadedSessions,
                            message = "Sync aborted: authenticated user changed or signed out during synchronization."
                        )
                    }

                    val result = dataSource.uploadDailyTelemetry(lockedUid, deviceId, daily)
                    if (result.isSuccess) {
                        dao.updateDailySyncStateIfUnmodified(
                            dateKey = daily.dateKey,
                            syncState = SyncStatus.SYNCED.name,
                            syncedAt = now,
                            expectedUpdatedAtMillis = daily.updatedAtMillis
                        )
                        uploadedDaily++
                    } else {
                        val err = result.exceptionOrNull() ?: RuntimeException("Unknown daily upload failure")
                        Log.w(TAG, "Failed to upload daily telemetry ${daily.dateKey}", err)
                        return@withContext SyncResult(
                            success = false,
                            uploadedDailyCount = uploadedDaily,
                            uploadedSessionCount = uploadedSessions,
                            error = err,
                            message = "Partial sync: uploaded $uploadedDaily daily record(s), stopped at ${daily.dateKey}."
                        )
                    }
                }

                for (session in pendingSessions) {
                    val activeUid = authUidProvider()
                    if (activeUid == null || activeUid != lockedUid) {
                        return@withContext SyncResult(
                            success = false,
                            uploadedDailyCount = uploadedDaily,
                            uploadedSessionCount = uploadedSessions,
                            message = "Sync aborted: authenticated user changed or signed out during synchronization."
                        )
                    }

                    val result = dataSource.uploadScrollSession(lockedUid, deviceId, session)
                    if (result.isSuccess) {
                        dao.updateSessionSyncStateIfUnmodified(
                            sessionId = session.sessionId,
                            syncState = SyncStatus.SYNCED.name,
                            expectedUpdatedAtMillis = session.updatedAtMillis
                        )
                        uploadedSessions++
                    } else {
                        val err = result.exceptionOrNull() ?: RuntimeException("Unknown session upload failure")
                        Log.w(TAG, "Failed to upload session ${session.sessionId}", err)
                        return@withContext SyncResult(
                            success = false,
                            uploadedDailyCount = uploadedDaily,
                            uploadedSessionCount = uploadedSessions,
                            error = err,
                            message = "Partial sync: uploaded $uploadedSessions session(s), stopped at ${session.sessionId}."
                        )
                    }
                }

                SyncResult(
                    success = true,
                    uploadedDailyCount = uploadedDaily,
                    uploadedSessionCount = uploadedSessions,
                    message = "Successfully synchronized $uploadedDaily daily record(s) and $uploadedSessions session(s) to device-scoped Firestore."
                )
            } catch (e: Exception) {
                Log.e(TAG, "Exception during telemetry cloud synchronization", e)
                SyncResult(
                    success = false,
                    uploadedDailyCount = uploadedDaily,
                    uploadedSessionCount = uploadedSessions,
                    error = e,
                    message = e.localizedMessage ?: "Cloud synchronization error."
                )
            }
        }
    }

    companion object {
        private const val TAG = "TelemetrySyncRepo"

        @Volatile
        private var INSTANCE: TelemetrySyncRepository? = null

        fun getInstance(context: Context): TelemetrySyncRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: createProductionInstance(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun createProductionInstance(appContext: Context): TelemetrySyncRepository {
            val lazyDataSource by lazy {
                runCatching {
                    val dbId = appContext.getString(R.string.firestore_database_id)
                    DeviceScopedFirestoreDataSource(FirebaseFirestore.getInstance(dbId))
                }.getOrNull()
            }
            return TelemetrySyncRepository(
                context = appContext,
                authUidProvider = { runCatching { Firebase.auth.currentUser?.uid }.getOrNull() },
                deviceIdProvider = { DeviceIdManager.getOrCreateDeviceId(appContext) },
                remoteDataSourceProvider = { lazyDataSource }
            )
        }
    }
}
