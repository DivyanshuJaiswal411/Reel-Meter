package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.auth.AuthRepository
import com.example.data.auth.AuthSessionState
import com.example.data.auth.AuthUserSnapshot
import com.example.data.auth.deriveHandleFromAuth
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.remote.CloudUserProfile
import com.example.data.remote.UserRepository
import com.example.data.remote.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthCloudUiState(
    val sessionState: AuthSessionState = AuthSessionState.SignedOut,
    val cloudProfile: CloudUserProfile? = null,
    val isCloudProfileLoading: Boolean = false,
    val isCloudMutating: Boolean = false,
    val cloudErrorMessage: String? = null,
    val bannerMessage: String? = null
) {
    val signedInUser: AuthUserSnapshot?
        get() = (sessionState as? AuthSessionState.SignedIn)?.user

    val isSignedIn: Boolean
        get() = signedInUser != null

    val isAuthLoading: Boolean
        get() = sessionState is AuthSessionState.Loading
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModel(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthCloudUiState(sessionState = authRepository.sessionState.value)
    )
    val uiState: StateFlow<AuthCloudUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            authRepository.restoreSessionSilently()
        }
        observeAuthAndProfile()
    }

    private fun observeAuthAndProfile() {
        viewModelScope.launch {
            authRepository.sessionState.collectLatest { session ->
                _uiState.update { state ->
                    val signedIn = session as? AuthSessionState.SignedIn
                    state.copy(
                        sessionState = session,
                        cloudProfile = if (signedIn == null) null else state.cloudProfile,
                        isCloudProfileLoading = signedIn != null,
                        cloudErrorMessage = when (session) {
                            is AuthSessionState.Error -> session.message
                            is AuthSessionState.Cancelled -> session.message
                            else -> if (signedIn == null) null else state.cloudErrorMessage
                        }
                    )
                }
            }
        }

        viewModelScope.launch {
            authRepository.sessionState
                .flatMapLatest { session ->
                    val user = (session as? AuthSessionState.SignedIn)?.user
                    if (user == null) {
                        flowOf(null)
                    } else {
                        _uiState.update { it.copy(isCloudProfileLoading = true, cloudErrorMessage = null) }
                        val localPrefs = preferencesRepository.preferencesFlow.first()
                        val ensureResult = userRepository.ensureUserDocument(user, localPrefs)
                        ensureResult.onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    cloudErrorMessage = friendlyFirestoreMessage(
                                        err,
                                        "Cloud profile sync unavailable offline."
                                    )
                                )
                            }
                        }
                        userRepository.observeUserProfile(user.uid)
                            .catch { error ->
                                val firestoreError = generateSequence(error) { it.cause }
                                    .filterIsInstance<FirebaseFirestoreException>()
                                    .firstOrNull()
                                if (firestoreError == null && error is CancellationException) throw error
                                val rootError = firestoreError ?: error
                                Log.w(TAG, "Profile observation error", rootError)
                                _uiState.update {
                                    it.copy(
                                        isCloudProfileLoading = false,
                                        cloudErrorMessage = friendlyFirestoreMessage(
                                            rootError,
                                            "Failed to observe cloud profile."
                                        )
                                    )
                                }
                                emit(null)
                            }
                    }
                }
                .collect { profile ->
                    _uiState.update {
                        it.copy(
                            cloudProfile = profile,
                            isCloudProfileLoading = false
                        )
                    }
                }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch {
            val result = authRepository.signInWithGoogle(activityContext)
            result.onSuccess { authUser ->
                val localPrefs = preferencesRepository.preferencesFlow.first()
                if (localPrefs.userEmail.isBlank() || localPrefs.userName == "Mindful User") {
                    preferencesRepository.updateProfile(
                        name = authUser.displayName,
                        handle = deriveHandleFromAuth(authUser.displayName, authUser.email),
                        email = authUser.email
                    )
                }
                userRepository.ensureUserDocument(authUser, localPrefs)
                    .onSuccess {
                        _uiState.update {
                            it.copy(
                                cloudErrorMessage = null,
                                bannerMessage = "Signed in as ${authUser.email.ifBlank { authUser.displayName }}"
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                cloudErrorMessage = friendlyFirestoreMessage(
                                    err,
                                    "Signed in, but cloud profile sync will retry when online."
                                ),
                                bannerMessage = "Signed in with Google (cloud profile pending connection)"
                            )
                        }
                    }
            }.onFailure { err ->
                val session = authRepository.sessionState.value
                val banner = when (session) {
                    is AuthSessionState.Cancelled -> session.message
                    is AuthSessionState.Error -> session.message
                    else -> err.localizedMessage ?: "Google Sign-In failed"
                }
                _uiState.update { it.copy(bannerMessage = banner) }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            authRepository.signOut()
            _uiState.update {
                it.copy(
                    sessionState = AuthSessionState.SignedOut,
                    cloudProfile = null,
                    isCloudProfileLoading = false,
                    cloudErrorMessage = null,
                    bannerMessage = "Signed out. Local telemetry remains saved on your device."
                )
            }
        }
    }

    fun syncProfileUpdateIfSignedIn(
        name: String,
        handle: String,
        email: String,
        dailyReelQuota: Int,
        dailyMinuteQuota: Int
    ) {
        if (authRepository.currentUser == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCloudMutating = true) }
            userRepository.updateUserProfile(
                displayName = name,
                handle = handle,
                email = email,
                dailyReelQuota = dailyReelQuota,
                dailyMinuteQuota = dailyMinuteQuota
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        isCloudMutating = false,
                        cloudErrorMessage = null,
                        bannerMessage = "Cloud profile updated"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCloudMutating = false,
                        cloudErrorMessage = friendlyFirestoreMessage(err, "Could not update cloud profile.")
                    )
                }
            }
        }
    }

    fun backupSettingsToCloud() {
        if (authRepository.currentUser == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCloudMutating = true) }
            val prefs = preferencesRepository.preferencesFlow.first()
            userRepository.saveCloudSettings(prefs)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isCloudMutating = false,
                            cloudErrorMessage = null,
                            bannerMessage = "Settings document saved to Firestore"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCloudMutating = false,
                            cloudErrorMessage = friendlyFirestoreMessage(err, "Could not save settings to cloud.")
                        )
                    }
                }
        }
    }

    fun clearBanner() {
        authRepository.dismissAuthNotice()
        _uiState.update { it.copy(bannerMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        authRepository.dispose()
    }

    companion object {
        private const val TAG = "AuthViewModel"

        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    val databaseId = appContext.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    AuthViewModel(
                        authRepository = AuthRepository(appContext),
                        userRepository = UserRepository(db),
                        preferencesRepository = UserPreferencesRepository(appContext)
                    )
                }
            }
        }
    }
}
