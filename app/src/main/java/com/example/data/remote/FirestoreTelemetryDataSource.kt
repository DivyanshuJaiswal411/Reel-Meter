package com.example.data.remote

import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.ScrollSessionEntity
import com.example.data.local.SyncStatus
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

class FirestoreTelemetryDataSource(
    private val db: FirebaseFirestore
) {
    private fun dailyCol(uid: String) = db.collection("users").document(uid).collection("daily_stats")
    private fun sessionsCol(uid: String) = db.collection("users").document(uid).collection("sessions")

    suspend fun uploadDailyTelemetry(uid: String, item: DailyTelemetryEntity): Result<Unit> {
        return try {
            val docRef = dailyCol(uid).document(item.dateKey)
            val data = linkedMapOf<String, Any>(
                "userId" to uid,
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

    suspend fun uploadScrollSession(uid: String, item: ScrollSessionEntity): Result<Unit> {
        return try {
            val docRef = sessionsCol(uid).document(item.sessionId)
            val data = linkedMapOf<String, Any>(
                "userId" to uid,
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
