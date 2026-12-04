package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.auth.AuthUserSnapshot
import com.example.data.auth.deriveHandleFromAuth
import com.example.data.preferences.UserPreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class UserRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing cloud user data.")
    }

    private fun userDocRef(uid: String) = db.collection("users").document(uid)

    private fun settingsDocRef(uid: String, settingsId: String = DEFAULT_SETTINGS_ID) =
        userDocRef(uid).collection("settings").document(settingsId)

    fun observeUserProfile(userId: String): Flow<CloudUserProfile?> = flow {
        if (userId.isBlank() || auth.currentUser?.uid != userId) {
            emit(null)
            return@flow
        }
        val path = "users/$userId"
        emitAll(
            userDocRef(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        CloudUserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getUserProfile(userId: String): Result<CloudUserProfile?> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch; refusing cross-user profile read." }
            val snapshot = userDocRef(uid).get().await()
            val profile = snapshot.toObject(
                CloudUserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    /**
     * Ensures `users/{uid}` and `users/{uid}/settings/preferences` exist after Google Sign-In.
     * Preserves any pre-existing cloud profile if already created.
     */
    suspend fun ensureUserDocument(
        authUser: AuthUserSnapshot,
        localPrefs: UserPreferences
    ): Result<CloudUserProfile> {
        val path = "users/${authUser.uid}"
        return try {
            val uid = requireUserId()
            check(uid == authUser.uid) { "Signed-in user changed before cloud bootstrap." }

            val docRef = userDocRef(uid)
            val existingSnap = docRef.get().await()
            val profile = if (existingSnap.exists()) {
                existingSnap.toObject(
                    CloudUserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: CloudUserProfile(
                    id = uid,
                    userId = uid,
                    displayName = authUser.displayName,
                    handle = deriveHandleFromAuth(authUser.displayName, authUser.email),
                    email = authUser.email,
                    photoUrl = authUser.photoUrl,
                    dailyReelQuota = localPrefs.dailyReelQuota.toLong(),
                    dailyMinuteQuota = localPrefs.dailyMinuteQuota.toLong()
                )
            } else {
                val created = CloudUserProfile(
                    userId = uid,
                    displayName = authUser.displayName.trim().ifBlank { "Mindful User" }.take(60),
                    handle = deriveHandleFromAuth(authUser.displayName, authUser.email),
                    email = authUser.email.trim().take(120),
                    photoUrl = authUser.photoUrl,
                    dailyReelQuota = localPrefs.dailyReelQuota.toLong().coerceIn(10L, 1000L),
                    dailyMinuteQuota = localPrefs.dailyMinuteQuota.toLong().coerceIn(10L, 720L)
                )
                docRef.set(created.toCreateMap()).await()
                created.copy(id = uid)
            }

            // Initialize users/{uid}/settings/preferences if absent so schema parity is verified
            val settingsRef = settingsDocRef(uid)
            val settingsSnap = settingsRef.get().await()
            if (!settingsSnap.exists()) {
                val initialSettings = CloudUserSettings.fromPreferences(uid, localPrefs)
                settingsRef.set(initialSettings.toCreateMap()).await()
            }

            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserProfile(
        displayName: String,
        handle: String,
        email: String,
        dailyReelQuota: Int,
        dailyMinuteQuota: Int
    ): Result<Unit> {
        val currentUid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$currentUid"
        return try {
            val uid = requireUserId()
            val cleanName = displayName.trim().ifBlank { "Mindful User" }.take(60)
            val cleanHandle = handle.trim().let {
                if (it.isBlank()) "@user" else if (it.startsWith("@")) it else "@$it"
            }.take(40)
            val cleanEmail = email.trim().take(120)
            val cleanReelQuota = dailyReelQuota.toLong().coerceIn(10L, 1000L)
            val cleanMinuteQuota = dailyMinuteQuota.toLong().coerceIn(10L, 720L)

            val docRef = userDocRef(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val created = CloudUserProfile(
                    userId = uid,
                    displayName = cleanName,
                    handle = cleanHandle,
                    email = cleanEmail,
                    dailyReelQuota = cleanReelQuota,
                    dailyMinuteQuota = cleanMinuteQuota
                )
                docRef.set(created.toCreateMap()).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to cleanName,
                        "handle" to cleanHandle,
                        "email" to cleanEmail,
                        "dailyReelQuota" to cleanReelQuota,
                        "dailyMinuteQuota" to cleanMinuteQuota,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveCloudSettings(prefs: UserPreferences): Result<Unit> {
        val currentUid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$currentUid/settings/$DEFAULT_SETTINGS_ID"
        return try {
            val uid = requireUserId()
            val ref = settingsDocRef(uid)
            val model = CloudUserSettings.fromPreferences(uid, prefs)
            val existing = ref.get().await()
            if (!existing.exists()) {
                ref.set(model.toCreateMap()).await()
            } else {
                ref.update(model.toUpdateMap()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun getCloudSettings(): Result<CloudUserSettings?> {
        val currentUid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$currentUid/settings/$DEFAULT_SETTINGS_ID"
        return try {
            val uid = requireUserId()
            val snap = settingsDocRef(uid).get().await()
            val settings = snap.toObject(
                CloudUserSettings::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_SETTINGS_ID = "preferences"
    }
}
