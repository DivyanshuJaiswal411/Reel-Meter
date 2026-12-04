package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class AuthUserSnapshot(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String? = null,
    val isEmailVerified: Boolean = false
)

sealed interface AuthSessionState {
    data object SignedOut : AuthSessionState
    data object Loading : AuthSessionState
    data class SignedIn(val user: AuthUserSnapshot) : AuthSessionState
    data class Cancelled(val message: String = "Google Sign-In was cancelled.") : AuthSessionState
    data class Error(val message: String) : AuthSessionState
}

internal fun FirebaseUser.toAuthSnapshot(): AuthUserSnapshot {
    val safeName = displayName?.trim().takeIf { !it.isNullOrEmpty() }
        ?: email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        ?: "Mindful User"
    return AuthUserSnapshot(
        uid = uid,
        displayName = safeName,
        email = email.orEmpty(),
        photoUrl = photoUrl?.toString(),
        isEmailVerified = isEmailVerified
    )
}

internal fun deriveHandleFromAuth(displayName: String, email: String): String {
    val base = email.substringBefore('@')
        .ifBlank { displayName }
        .lowercase()
        .replace(Regex("[^a-z0-9_]+"), "")
        .take(30)
        .ifBlank { "user" }
    return "@$base"
}

internal fun mapAuthThrowableMessage(error: Throwable): String {
    return when (error) {
        is FirebaseNetworkException ->
            "Network unavailable. You can keep using ReelMeter offline and sign in when connected."
        is NoCredentialException ->
            "No saved Google account available on this device yet. Tap Sign in with Google to add one."
        else -> error.localizedMessage ?: "Google Sign-In failed. Please try again."
    }
}

class AuthRepository(
    context: Context,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val appContext = context.applicationContext
    private val credentialManager: CredentialManager = CredentialManager.create(appContext)

    private val _sessionState = MutableStateFlow(
        auth.currentUser?.let { AuthSessionState.SignedIn(it.toAuthSnapshot()) }
            ?: AuthSessionState.SignedOut
    )
    val sessionState: StateFlow<AuthSessionState> = _sessionState.asStateFlow()

    val currentUser: FirebaseUser?
        get() = auth.currentUser

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        _sessionState.value = if (user != null) {
            AuthSessionState.SignedIn(user.toAuthSnapshot())
        } else {
            val current = _sessionState.value
            if (current is AuthSessionState.Error || current is AuthSessionState.Cancelled) {
                current
            } else {
                AuthSessionState.SignedOut
            }
        }
    }

    init {
        auth.addAuthStateListener(authStateListener)
    }

    fun observeAuthUser(): Flow<AuthUserSnapshot?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser?.toAuthSnapshot())
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /**
     * Checks persisted Firebase session first; if absent, attempts silent authorized-account
     * restoration via GetGoogleIdOption (one credential option per request). Offline or missing
     * credentials gracefully preserve SignedOut without blocking local telemetry.
     */
    suspend fun restoreSessionSilently(): AuthSessionState {
        auth.currentUser?.let { existing ->
            val signedIn = AuthSessionState.SignedIn(existing.toAuthSnapshot())
            _sessionState.value = signedIn
            return signedIn
        }

        val clientId = resolveWebClientId() ?: return AuthSessionState.SignedOut
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val credential = credentialManager.getCredential(appContext, request).credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                val user = result.user
                if (user != null) {
                    AuthSessionState.SignedIn(user.toAuthSnapshot()).also { _sessionState.value = it }
                } else {
                    AuthSessionState.SignedOut
                }
            } else {
                AuthSessionState.SignedOut
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Silent Google session restore skipped: ${e.javaClass.simpleName}")
            AuthSessionState.SignedOut
        }
    }

    /**
     * Interactive Google Sign-In using GetSignInWithGoogleOption (exactly one option per
     * GetCredentialRequest for API 36 compatibility). Requires an Activity context for the
     * Credential Manager bottom sheet.
     */
    suspend fun signInWithGoogle(activityContext: Context): Result<AuthUserSnapshot> {
        val clientId = resolveWebClientId()
        if (clientId.isNullOrBlank()) {
            val msg = "Google Sign-In configuration missing: default_web_client_id not found"
            _sessionState.value = AuthSessionState.Error(msg)
            return Result.failure(IllegalStateException(msg))
        }

        val activity = activityContext as? Activity
        if (activity == null) {
            val msg = "An active screen is required to show Google Sign-In."
            _sessionState.value = AuthSessionState.Error(msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        _sessionState.value = AuthSessionState.Loading

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val credential = credentialManager.getCredential(activity, request).credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val authResult = auth.signInWithCredential(
                    GoogleAuthProvider.getCredential(idToken, null)
                ).await()
                val user = authResult.user
                    ?: throw IllegalStateException("Firebase Auth returned no user after Google credential exchange.")
                val snapshot = user.toAuthSnapshot()
                _sessionState.value = AuthSessionState.SignedIn(snapshot)
                Result.success(snapshot)
            } else {
                val msg = "Unexpected credential type returned by Credential Manager."
                _sessionState.value = AuthSessionState.Error(msg)
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            _sessionState.value = AuthSessionState.Cancelled("Google Sign-In was cancelled. You can continue using ReelMeter offline.")
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            val msg = mapAuthThrowableMessage(e)
            _sessionState.value = AuthSessionState.Error(msg)
            Result.failure(e)
        }
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                auth.signOut()
                _sessionState.value = AuthSessionState.SignedOut
            }
        }
    }

    fun dismissAuthNotice() {
        val current = _sessionState.value
        if (current is AuthSessionState.Cancelled || current is AuthSessionState.Error) {
            _sessionState.value = auth.currentUser?.let { AuthSessionState.SignedIn(it.toAuthSnapshot()) }
                ?: AuthSessionState.SignedOut
        }
    }

    fun dispose() {
        auth.removeAuthStateListener(authStateListener)
    }

    private fun resolveWebClientId(): String? {
        return try {
            appContext.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val TAG = "Auth"
    }
}
