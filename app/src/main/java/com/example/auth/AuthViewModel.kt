package com.example.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val sessionState: AuthSessionState = AuthSessionState.Loading,
    val isSigningIn: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

/**
 * Coordinates Google Sign-In ONLY authentication, verified-account enforcement
 * (`FirebaseUser.isEmailVerified == true`), session restoration, expired-credential
 * handling, and clean sign-out without disturbing local AES-256-GCM encryption keys.
 */
class AuthViewModel(
    private val authRepository: GoogleAuthDataSource
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private var sessionEpoch: Long = 0L
    private var signOutJob: Job? = null

    init {
        initializeSession()
    }

    fun initializeSession() {
        val cached = authRepository.currentUserSnapshot()
        if (cached == null) {
            _uiState.update {
                it.copy(
                    sessionState = AuthSessionState.Unauthenticated(),
                    isSigningIn = false
                )
            }
            return
        }

        // Immediately reject any cached unverified session before touching protected screens
        if (!cached.isEmailVerified) {
            viewModelScope.launch {
                authRepository.signOut()
                _uiState.update {
                    AuthUiState(
                        sessionState = AuthSessionState.Unauthenticated(
                            noticeMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                        ),
                        errorMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    sessionState = AuthSessionState.Loading,
                    errorMessage = null
                )
            }
            when (val result = authRepository.reloadAndRefreshSession()) {
                is GoogleAuthResult.Success -> {
                    if (result.user.isEmailVerified) {
                        _uiState.update {
                            it.copy(
                                sessionState = AuthSessionState.AuthenticatedVerified(
                                    uid = result.user.uid,
                                    email = result.user.email,
                                    displayName = result.user.displayName,
                                    sessionId = ++sessionEpoch
                                ),
                                isSigningIn = false,
                                errorMessage = null,
                                infoMessage = null
                            )
                        }
                    } else {
                        authRepository.signOut()
                        _uiState.update {
                            AuthUiState(
                                sessionState = AuthSessionState.Unauthenticated(
                                    noticeMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                                ),
                                errorMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                            )
                        }
                    }
                }

                is GoogleAuthResult.UnverifiedAccount -> {
                    authRepository.signOut()
                    _uiState.update {
                        AuthUiState(
                            sessionState = AuthSessionState.Unauthenticated(
                                noticeMessage = result.message
                            ),
                            errorMessage = result.message
                        )
                    }
                }

                GoogleAuthResult.Cancelled -> {
                    _uiState.update {
                        AuthUiState(sessionState = AuthSessionState.Unauthenticated())
                    }
                }

                is GoogleAuthResult.Error -> {
                    if (result.isSessionExpired) {
                        authRepository.signOut()
                        _uiState.update {
                            AuthUiState(
                                sessionState = AuthSessionState.Unauthenticated(
                                    noticeMessage = result.message
                                ),
                                errorMessage = result.message
                            )
                        }
                    } else {
                        // Offline cold start for a previously verified Google account:
                        // restore local session while Firestore listeners continue enforcing token readiness.
                        _uiState.update {
                            it.copy(
                                sessionState = AuthSessionState.AuthenticatedVerified(
                                    uid = cached.uid,
                                    email = cached.email,
                                    displayName = cached.displayName,
                                    sessionId = ++sessionEpoch
                                ),
                                isSigningIn = false,
                                errorMessage = null,
                                infoMessage = null
                            )
                        }
                    }
                }
            }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_uiState.value.isSigningIn) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSigningIn = true,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            // Ensure any in-flight sign-out and credential-state clear finishes before launching sign-in
            signOutJob?.join()
            when (val result = authRepository.signInWithGoogle(activityContext)) {
                is GoogleAuthResult.Success -> {
                    if (result.user.isEmailVerified) {
                        _uiState.update {
                            AuthUiState(
                                sessionState = AuthSessionState.AuthenticatedVerified(
                                    uid = result.user.uid,
                                    email = result.user.email,
                                    displayName = result.user.displayName,
                                    sessionId = ++sessionEpoch
                                ),
                                isSigningIn = false
                            )
                        }
                    } else {
                        authRepository.signOut()
                        _uiState.update {
                            AuthUiState(
                                sessionState = AuthSessionState.Unauthenticated(
                                    noticeMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                                ),
                                isSigningIn = false,
                                errorMessage = FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                            )
                        }
                    }
                }

                GoogleAuthResult.Cancelled -> {
                    _uiState.update {
                        it.copy(
                            sessionState = AuthSessionState.Unauthenticated(),
                            isSigningIn = false,
                            errorMessage = null,
                            infoMessage = "Google Sign-In was cancelled."
                        )
                    }
                }

                is GoogleAuthResult.UnverifiedAccount -> {
                    authRepository.signOut()
                    _uiState.update {
                        AuthUiState(
                            sessionState = AuthSessionState.Unauthenticated(
                                noticeMessage = result.message
                            ),
                            isSigningIn = false,
                            errorMessage = result.message
                        )
                    }
                }

                is GoogleAuthResult.Error -> {
                    if (result.isSessionExpired) {
                        authRepository.signOut()
                    }
                    _uiState.update {
                        it.copy(
                            sessionState = AuthSessionState.Unauthenticated(),
                            isSigningIn = false,
                            errorMessage = result.message,
                            infoMessage = null
                        )
                    }
                }
            }
        }
    }

    fun signOut(noticeMessage: String? = null) {
        signOutJob = viewModelScope.launch {
            authRepository.signOut()
            _uiState.update {
                AuthUiState(
                    sessionState = AuthSessionState.Unauthenticated(noticeMessage = noticeMessage),
                    isSigningIn = false,
                    infoMessage = noticeMessage
                )
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    companion object {
        fun factory(
            appContext: Context,
            authRepository: GoogleAuthDataSource = FirebaseGoogleAuthRepository(appContext.applicationContext)
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AuthViewModel(authRepository = authRepository) as T
            }
        }
    }
}
