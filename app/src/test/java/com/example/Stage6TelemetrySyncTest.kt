package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.ReelTelemetryDao
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.sync.DeviceIdManager
import com.example.data.sync.DeviceTelemetryRemoteDataSource
import com.example.data.sync.ManualSyncCoordinator
import com.example.data.sync.TelemetrySyncRepository
import com.example.data.telemetry.TelemetrySyncOutcome
import com.example.data.telemetry.TrackingStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage6TelemetrySyncTest {

    private lateinit var context: Context
    private lateinit var database: ReelMeterDatabase
    private lateinit var dao: ReelTelemetryDao

    @Before
    fun setUp() = runTest {
        context = ApplicationProvider.getApplicationContext()
        database = ReelMeterDatabase.getInstance(context)
        dao = database.telemetryDao()
        clearAllTables()
    }

    @After
    fun tearDown() = runTest {
        clearAllTables()
    }

    private suspend fun clearAllTables() {
        dao.clearDaily()
        dao.clearSessions()
        dao.clearHourly()
        dao.clearCheckpoint()
    }

    private fun sampleDaily(
        dateKey: String,
        fgSeconds: Int = 1500,
        estReelSeconds: Int = 975,
        reelsEstimated: Int = 40,
        syncState: String = SyncStatus.PENDING_UPLOAD.name,
        updatedAtMillis: Long = 1_764_580_000_000L
    ) = DailyTelemetryEntity(
        dateKey = dateKey,
        dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
        dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
        shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
        fullDayName = TelemetryDateUtils.fullDayName(dateKey),
        instagramForegroundSeconds = fgSeconds,
        estimatedReelSeconds = estReelSeconds,
        reelsDetected = 0,
        reelsEstimated = reelsEstimated,
        accuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
        sessionsCount = 3,
        longestSessionSeconds = 600,
        peakHour = 21,
        peakTimeLabel = "9:00 PM",
        syncState = syncState,
        updatedAtMillis = updatedAtMillis
    )

    private fun sampleSession(
        sessionId: String,
        dateKey: String = "2026-12-01",
        fgSeconds: Int = 500,
        syncState: String = SyncStatus.PENDING_UPLOAD.name,
        updatedAtMillis: Long = 1_764_580_000_000L
    ) = ScrollSessionEntity(
        sessionId = sessionId,
        dateKey = dateKey,
        startTimeMillis = 1_764_570_000_000L,
        endTimeMillis = 1_764_570_000_000L + fgSeconds * 1000L,
        instagramForegroundSeconds = fgSeconds,
        estimatedReelSeconds = (fgSeconds * 0.65f).toInt(),
        reelsDetected = 0,
        reelsEstimated = 12,
        accuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE.name,
        source = "USAGE_EVENTS",
        category = "Medium scroll",
        syncState = syncState,
        updatedAtMillis = updatedAtMillis
    )

    private class FakeDeviceTelemetryRemoteDataSource(
        var onDailyUpload: (suspend (uid: String, deviceId: String, item: DailyTelemetryEntity) -> Result<Unit>)? = null,
        var onSessionUpload: (suspend (uid: String, deviceId: String, item: ScrollSessionEntity) -> Result<Unit>)? = null
    ) : DeviceTelemetryRemoteDataSource {
        val dailyDocs = linkedMapOf<String, DailyTelemetryEntity>()
        val sessionDocs = linkedMapOf<String, ScrollSessionEntity>()
        val dailyUploadCalls = mutableListOf<String>()
        val sessionUploadCalls = mutableListOf<String>()

        override suspend fun uploadDailyTelemetry(
            uid: String,
            deviceId: String,
            item: DailyTelemetryEntity
        ): Result<Unit> {
            val path = "users/$uid/devices/$deviceId/daily_stats/${item.dateKey}"
            dailyUploadCalls.add(path)
            val custom = onDailyUpload?.invoke(uid, deviceId, item)
            if (custom != null) {
                if (custom.isSuccess) dailyDocs[path] = item
                return custom
            }
            dailyDocs[path] = item
            return Result.success(Unit)
        }

        override suspend fun uploadScrollSession(
            uid: String,
            deviceId: String,
            item: ScrollSessionEntity
        ): Result<Unit> {
            val path = "users/$uid/devices/$deviceId/sessions/${item.sessionId}"
            sessionUploadCalls.add(path)
            val custom = onSessionUpload?.invoke(uid, deviceId, item)
            if (custom != null) {
                if (custom.isSuccess) sessionDocs[path] = item
                return custom
            }
            sessionDocs[path] = item
            return Result.success(Unit)
        }
    }

    @Test
    fun `deviceIdManager generates stable non-sensitive UUID persisted across calls`() = runTest {
        val id1 = DeviceIdManager.getOrCreateDeviceId(context)
        val id2 = DeviceIdManager.getOrCreateDeviceId(context)

        assertTrue(id1.startsWith("dev_"))
        assertTrue(id1.length > 10)
        assertEquals(id1, id2)
    }

    @Test
    fun `device A and device B sync to isolated device-scoped Firestore paths without overwriting`() = runTest {
        val remote = FakeDeviceTelemetryRemoteDataSource()
        val uid = "user_alice_123"
        val dateKey = "2026-12-01"
        val sessionId = "ue_2026-12-01_1764570000000"

        // Device A syncs 1500s
        dao.upsertDaily(sampleDaily(dateKey, fgSeconds = 1500))
        dao.upsertSession(sampleSession(sessionId, dateKey, fgSeconds = 500))
        val repoDeviceA = TelemetrySyncRepository(
            context = context,
            authUidProvider = { uid },
            deviceIdProvider = { "dev_alpha" },
            remoteDataSourceProvider = { remote }
        )
        val resA = repoDeviceA.syncPendingTelemetry()
        assertTrue(resA.success)
        assertEquals(1, resA.uploadedDailyCount)
        assertEquals(1, resA.uploadedSessionCount)

        // Device B syncs 2400s for the same dateKey and sessionId
        dao.upsertDaily(sampleDaily(dateKey, fgSeconds = 2400, syncState = SyncStatus.PENDING_UPLOAD.name))
        dao.upsertSession(sampleSession(sessionId, dateKey, fgSeconds = 900, syncState = SyncStatus.PENDING_UPLOAD.name))
        val repoDeviceB = TelemetrySyncRepository(
            context = context,
            authUidProvider = { uid },
            deviceIdProvider = { "dev_beta" },
            remoteDataSourceProvider = { remote }
        )
        val resB = repoDeviceB.syncPendingTelemetry()
        assertTrue(resB.success)

        val pathDailyA = "users/$uid/devices/dev_alpha/daily_stats/$dateKey"
        val pathDailyB = "users/$uid/devices/dev_beta/daily_stats/$dateKey"
        val pathSessionA = "users/$uid/devices/dev_alpha/sessions/$sessionId"
        val pathSessionB = "users/$uid/devices/dev_beta/sessions/$sessionId"

        assertEquals(1500, remote.dailyDocs[pathDailyA]?.instagramForegroundSeconds)
        assertEquals(2400, remote.dailyDocs[pathDailyB]?.instagramForegroundSeconds)
        assertEquals(500, remote.sessionDocs[pathSessionA]?.instagramForegroundSeconds)
        assertEquals(900, remote.sessionDocs[pathSessionB]?.instagramForegroundSeconds)
    }

    @Test
    fun `repeated synchronization is idempotent and skips already synced records`() = runTest {
        val remote = FakeDeviceTelemetryRemoteDataSource()
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        dao.upsertDaily(sampleDaily("2026-12-01"))
        dao.upsertSession(sampleSession("ue_2026-12-01_1000"))

        val first = repo.syncPendingTelemetry()
        assertTrue(first.success)
        assertEquals(1, first.uploadedDailyCount)
        assertEquals(1, first.uploadedSessionCount)
        assertEquals(1, remote.dailyUploadCalls.size)
        assertEquals(1, remote.sessionUploadCalls.size)

        // Second sync finds zero pending rows and performs zero network writes
        val second = repo.syncPendingTelemetry()
        assertTrue(second.success)
        assertEquals(0, second.uploadedDailyCount)
        assertEquals(0, second.uploadedSessionCount)
        assertEquals(1, remote.dailyUploadCalls.size)
        assertEquals(1, remote.sessionUploadCalls.size)
    }

    @Test
    fun `session document IDs remain stable across initial sync and subsequent re-sync`() = runTest {
        val remote = FakeDeviceTelemetryRemoteDataSource()
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        val stableId = "ue_2026-12-01_1764570000000"
        dao.upsertSession(sampleSession(stableId, fgSeconds = 300))
        assertTrue(repo.syncPendingTelemetry().success)

        // Updated session re-uploads to the exact same Firestore document path
        dao.upsertSession(sampleSession(stableId, fgSeconds = 420, syncState = SyncStatus.PENDING_UPLOAD.name))
        assertTrue(repo.syncPendingTelemetry().success)

        val expectedPath = "users/uid_alice/devices/dev_one/sessions/$stableId"
        assertEquals(1, remote.sessionDocs.size)
        assertEquals(420, remote.sessionDocs[expectedPath]?.instagramForegroundSeconds)
        assertEquals(listOf(expectedPath, expectedPath), remote.sessionUploadCalls)
    }

    @Test
    fun `partial batch failure marks confirmed records SYNCED and leaves failed records pending for retry`() = runTest {
        var shouldFailDay2 = true
        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, item ->
                if (shouldFailDay2 && item.dateKey == "2026-12-02") {
                    Result.failure(IOException("Simulated transient network error"))
                } else {
                    Result.success(Unit)
                }
            }
        )
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )

        dao.upsertDaily(sampleDaily("2026-12-01"))
        dao.upsertDaily(sampleDaily("2026-12-02"))
        dao.upsertSession(sampleSession("ue_2026-12-02_1000", "2026-12-02"))

        val partial = repo.syncPendingTelemetry()
        assertFalse(partial.success)
        assertEquals(1, partial.uploadedDailyCount)
        assertEquals(0, partial.uploadedSessionCount)

        val row1AfterPartial = dao.getDailyByKeyOnce("2026-12-01")
        val row2AfterPartial = dao.getDailyByKeyOnce("2026-12-02")
        assertEquals(SyncStatus.SYNCED.name, row1AfterPartial?.syncState)
        assertNotNull(row1AfterPartial?.lastSyncedAtMillis)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, row2AfterPartial?.syncState)
        assertNull(row2AfterPartial?.lastSyncedAtMillis)
        assertEquals(1, dao.getPendingSessions().size)

        // Retry after network recovers uploads only remaining pending records
        shouldFailDay2 = false
        val retry = repo.syncPendingTelemetry()
        assertTrue(retry.success)
        assertEquals(1, retry.uploadedDailyCount)
        assertEquals(1, retry.uploadedSessionCount)
        assertTrue(dao.getPendingDaily().isEmpty())
        assertTrue(dao.getPendingSessions().isEmpty())
    }

    @Test
    fun `concurrent syncPendingTelemetry calls share Mutex and serialize without overlapping uploads`() = runTest {
        val activeUploads = AtomicInteger(0)
        val maxConcurrentUploads = AtomicInteger(0)

        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, _ ->
                val current = activeUploads.incrementAndGet()
                maxConcurrentUploads.updateAndGet { prev -> maxOf(prev, current) }
                delay(40)
                activeUploads.decrementAndGet()
                Result.success(Unit)
            }
        )

        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        dao.upsertDaily(sampleDaily("2026-12-01"))
        dao.upsertDaily(sampleDaily("2026-12-02"))

        val results = listOf(
            async { repo.syncPendingTelemetry() },
            async { repo.syncPendingTelemetry() }
        ).awaitAll()

        assertTrue(results.all { it.success })
        assertEquals(1, maxConcurrentUploads.get())
        // First caller uploads both records; second caller acquires lock afterward and uploads 0
        assertEquals(2, results.sumOf { it.uploadedDailyCount })
        assertEquals(2, remote.dailyUploadCalls.size)
    }

    @Test
    fun `unauthenticated sync aborts without uploading or altering pending Room telemetry`() = runTest {
        val remote = FakeDeviceTelemetryRemoteDataSource()
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { null },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        dao.upsertDaily(sampleDaily("2026-12-01"))

        val result = repo.syncPendingTelemetry()
        assertFalse(result.success)
        assertTrue(result.message.contains("Not signed in", ignoreCase = true))
        assertTrue(remote.dailyUploadCalls.isEmpty())
        assertEquals(1, dao.getPendingDaily().size)
    }

    @Test
    fun `account switching mid-sync aborts immediately and never uploads under another user UID`() = runTest {
        var currentUid: String? = "uid_alice"
        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, item ->
                // Simulate account switch from Alice to Bob after first record uploads
                if (item.dateKey == "2026-12-01") {
                    currentUid = "uid_bob"
                }
                Result.success(Unit)
            }
        )
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { currentUid },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )

        dao.upsertDaily(sampleDaily("2026-12-01"))
        dao.upsertDaily(sampleDaily("2026-12-02"))
        dao.upsertSession(sampleSession("ue_2026-12-02_1000", "2026-12-02"))

        val result = repo.syncPendingTelemetry()
        assertFalse(result.success)
        assertTrue(result.message.contains("aborted", ignoreCase = true))
        assertEquals(1, result.uploadedDailyCount)
        assertEquals(0, result.uploadedSessionCount)

        // Only uid_alice path was written; ZERO writes happened under uid_bob
        assertTrue(remote.dailyDocs.keys.all { it.startsWith("users/uid_alice/") })
        assertFalse(remote.dailyDocs.keys.any { it.startsWith("users/uid_bob/") })
        assertTrue(remote.sessionDocs.isEmpty())

        // Remaining record stays PENDING_UPLOAD
        assertEquals(SyncStatus.SYNCED.name, dao.getDailyByKeyOnce("2026-12-01")?.syncState)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, dao.getDailyByKeyOnce("2026-12-02")?.syncState)
    }

    @Test
    fun `sign-out mid-sync aborts remaining uploads and preserves local Room telemetry`() = runTest {
        var currentUid: String? = "uid_alice"
        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, item ->
                if (item.dateKey == "2026-12-01") {
                    currentUid = null
                }
                Result.success(Unit)
            }
        )
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { currentUid },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )

        dao.upsertDaily(sampleDaily("2026-12-01", fgSeconds = 1100))
        dao.upsertDaily(sampleDaily("2026-12-02", fgSeconds = 2200))

        val result = repo.syncPendingTelemetry()
        assertFalse(result.success)
        assertEquals(1, result.uploadedDailyCount)

        // Local Room telemetry remains intact and queryable after sign-out
        val allLocal = dao.getAllDailyOnce()
        assertEquals(2, allLocal.size)
        assertEquals(1100, dao.getDailyByKeyOnce("2026-12-01")?.instagramForegroundSeconds)
        assertEquals(2200, dao.getDailyByKeyOnce("2026-12-02")?.instagramForegroundSeconds)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, dao.getDailyByKeyOnce("2026-12-02")?.syncState)
    }

    @Test
    fun `offline failure preserves pending records and Room remains single source of truth`() = runTest {
        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, _ -> Result.failure(IOException("Offline")) }
        )
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        dao.upsertDaily(sampleDaily("2026-12-01", fgSeconds = 2000))

        val result = repo.syncPendingTelemetry()
        assertFalse(result.success)
        val localRow = dao.getDailyByKeyOnce("2026-12-01")
        assertNotNull(localRow)
        assertEquals(2000, localRow?.instagramForegroundSeconds)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, localRow?.syncState)
    }

    @Test
    fun `concurrent local Room update during upload is not prematurely marked SYNCED`() = runTest {
        val dateKey = "2026-12-01"
        val remote = FakeDeviceTelemetryRemoteDataSource(
            onDailyUpload = { _, _, _ ->
                // Simulate ReelTrackingEngine writing newer telemetry while upload is in-flight
                dao.upsertDaily(
                    sampleDaily(
                        dateKey = dateKey,
                        fgSeconds = 2500,
                        syncState = SyncStatus.PENDING_UPLOAD.name,
                        updatedAtMillis = 2_000_000_000_000L
                    )
                )
                Result.success(Unit)
            }
        )
        val repo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )

        dao.upsertDaily(
            sampleDaily(
                dateKey = dateKey,
                fgSeconds = 1500,
                syncState = SyncStatus.PENDING_UPLOAD.name,
                updatedAtMillis = 1_000_000_000_000L
            )
        )

        val result = repo.syncPendingTelemetry()
        assertTrue(result.success)

        // Because Room row was updated concurrently with a newer updatedAtMillis, it stays PENDING_UPLOAD
        val after = dao.getDailyByKeyOnce(dateKey)
        assertEquals(2500, after?.instagramForegroundSeconds)
        assertEquals(SyncStatus.PENDING_UPLOAD.name, after?.syncState)
    }

    @Test
    fun `TelemetrySyncRepository getInstance returns singleton instance across callers`() {
        val instance1 = TelemetrySyncRepository.getInstance(context)
        val instance2 = TelemetrySyncRepository.getInstance(context)
        assertTrue(instance1 === instance2)
    }

    @Test
    fun `manualSyncCoordinator completes telemetry refresh before enqueueing cloud sync and uploads new pending rows`() = runTest {
        val coordinator = ManualSyncCoordinator()
        val remote = FakeDeviceTelemetryRemoteDataSource()
        val syncRepo = TelemetrySyncRepository(
            context = context,
            authUidProvider = { "uid_alice" },
            deviceIdProvider = { "dev_one" },
            remoteDataSourceProvider = { remote }
        )
        val timeline = mutableListOf<String>()
        var cloudResultUploadedDaily = 0
        var cloudResultUploadedSessions = 0

        val manualResult = coordinator.syncTelemetryThenEnqueueCloud(
            refreshTelemetry = {
                timeline.add("refresh_started")
                delay(25)
                dao.upsertDaily(sampleDaily("2026-12-04", fgSeconds = 1800, syncState = SyncStatus.PENDING_UPLOAD.name))
                dao.upsertSession(sampleSession("ue_2026-12-04_1764800000000", "2026-12-04", fgSeconds = 600))
                timeline.add("refresh_finished")
                TelemetrySyncOutcome(
                    trackingStatus = TrackingStatus.USAGE_BASED,
                    syncedFromSystem = true,
                    reconstructedSessionsCount = 1,
                    instagramForegroundMinutesToday = 30,
                    estimatedReelsToday = 42,
                    message = "Synced 1 session from UsageEvents"
                )
            },
            hasPendingUploads = { dao.getPendingDaily().isNotEmpty() || dao.getPendingSessions().isNotEmpty() },
            enqueueCloudSync = {
                timeline.add("enqueue_cloud_sync")
            }
        )

        assertTrue(manualResult.executed)
        assertTrue(manualResult.success)
        assertTrue(manualResult.telemetryRefreshed)
        assertTrue(manualResult.cloudSyncEnqueued)
        assertEquals(listOf("refresh_started", "refresh_finished", "enqueue_cloud_sync"), timeline)

        val cloudSyncResult = syncRepo.syncPendingTelemetry()
        cloudResultUploadedDaily = cloudSyncResult.uploadedDailyCount
        cloudResultUploadedSessions = cloudSyncResult.uploadedSessionCount

        assertTrue(cloudSyncResult.success)
        assertEquals(1, cloudResultUploadedDaily)
        assertEquals(1, cloudResultUploadedSessions)
        assertEquals(1, remote.dailyDocs.size)
        assertEquals(1, remote.sessionDocs.size)
        assertEquals(SyncStatus.SYNCED.name, dao.getDailyByKeyOnce("2026-12-04")?.syncState)
    }

    @Test
    fun `manualSyncCoordinator aborts on telemetry refresh failure without enqueueing or reporting cloud sync success`() = runTest {
        val coordinator = ManualSyncCoordinator()
        var enqueueInvocations = 0

        val exceptionResult = coordinator.syncTelemetryThenEnqueueCloud(
            refreshTelemetry = {
                throw IllegalStateException("UsageStatsManager failure")
            },
            hasPendingUploads = { true },
            enqueueCloudSync = { enqueueInvocations++ }
        )

        assertTrue(exceptionResult.executed)
        assertFalse(exceptionResult.success)
        assertFalse(exceptionResult.telemetryRefreshed)
        assertFalse(exceptionResult.cloudSyncEnqueued)
        assertEquals(0, enqueueInvocations)
        assertTrue(exceptionResult.message.contains("failed", ignoreCase = true))

        val unavailableWithoutPendingResult = coordinator.syncTelemetryThenEnqueueCloud(
            refreshTelemetry = {
                TelemetrySyncOutcome(
                    trackingStatus = TrackingStatus.PERMISSION_UNAVAILABLE,
                    syncedFromSystem = false,
                    reconstructedSessionsCount = 0,
                    instagramForegroundMinutesToday = 0,
                    estimatedReelsToday = 0,
                    message = "Usage Access permission required"
                )
            },
            hasPendingUploads = { false },
            enqueueCloudSync = { enqueueInvocations++ }
        )

        assertTrue(unavailableWithoutPendingResult.executed)
        assertFalse(unavailableWithoutPendingResult.success)
        assertFalse(unavailableWithoutPendingResult.cloudSyncEnqueued)
        assertEquals(0, enqueueInvocations)
    }

    @Test
    fun `manualSyncCoordinator rejects duplicate concurrent manual sync triggers`() = runTest {
        val coordinator = ManualSyncCoordinator()
        val refreshCount = AtomicInteger(0)
        val enqueueCount = AtomicInteger(0)

        val results = listOf(
            async {
                coordinator.syncTelemetryThenEnqueueCloud(
                    refreshTelemetry = {
                        refreshCount.incrementAndGet()
                        delay(60)
                        TelemetrySyncOutcome(
                            trackingStatus = TrackingStatus.USAGE_BASED,
                            syncedFromSystem = true,
                            reconstructedSessionsCount = 0,
                            instagramForegroundMinutesToday = 10,
                            estimatedReelsToday = 12,
                            message = "Telemetry up to date"
                        )
                    },
                    hasPendingUploads = { false },
                    enqueueCloudSync = { enqueueCount.incrementAndGet() }
                )
            },
            async {
                delay(10)
                coordinator.syncTelemetryThenEnqueueCloud(
                    refreshTelemetry = {
                        refreshCount.incrementAndGet()
                        TelemetrySyncOutcome(
                            trackingStatus = TrackingStatus.USAGE_BASED,
                            syncedFromSystem = true,
                            reconstructedSessionsCount = 0,
                            instagramForegroundMinutesToday = 10,
                            estimatedReelsToday = 12,
                            message = "Telemetry up to date"
                        )
                    },
                    hasPendingUploads = { false },
                    enqueueCloudSync = { enqueueCount.incrementAndGet() }
                )
            }
        ).awaitAll()

        assertEquals(1, refreshCount.get())
        assertEquals(1, enqueueCount.get())
        assertEquals(1, results.count { it.executed && it.success })
        assertEquals(1, results.count { !it.executed && !it.cloudSyncEnqueued })
    }
}
