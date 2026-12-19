package com.example.auth

/**
 * Represents the authenticated user snapshot returned by Firebase Authentication
 * after Google Sign-In.
 */
data class AuthUserSnapshot(
    val uid: String,
    val email: String,
    val displayName: String,
    val isEmailVerified: Boolean
)

/**
 * Top-level authentication session state machine (Google Sign-In only).
 * Financial data, Firestore sync listeners, VaultViewModel, and FriendsViewModel
 * are ONLY instantiated when the session reaches [AuthenticatedVerified]
 * (`FirebaseUser.isEmailVerified == true`).
 */
sealed interface AuthSessionState {
    data object Loading : AuthSessionState

    data class Unauthenticated(
        val noticeMessage: String? = null
    ) : AuthSessionState

    data class AuthenticatedVerified(
        val uid: String,
        val email: String,
        val displayName: String,
        val sessionId: Long = 0L
    ) : AuthSessionState
}

/**
 * Result returned by [GoogleAuthDataSource] authentication operations.
 */
sealed interface GoogleAuthResult {
    data class Success(val user: AuthUserSnapshot) : GoogleAuthResult

    data object Cancelled : GoogleAuthResult

    data class UnverifiedAccount(val message: String) : GoogleAuthResult

    data class Error(
        val message: String,
        val isSessionExpired: Boolean = false
    ) : GoogleAuthResult
}
