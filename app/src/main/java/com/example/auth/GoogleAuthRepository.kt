package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Data source abstraction for Google Sign-In via Android Credential Manager and Firebase Auth.
 */
interface GoogleAuthDataSource {
    fun currentUserSnapshot(): AuthUserSnapshot?

    suspend fun signInWithGoogle(activityContext: Context): GoogleAuthResult

    suspend fun reloadAndRefreshSession(): GoogleAuthResult

    suspend fun signOut()
}

/**
 * Production Firebase Authentication + Jetpack Credential Manager implementation for
 * VaultLedger (Google Sign-In ONLY, Firebase Spark plan).
 *
 * Security guarantees:
 * - Resolves the OAuth Web Client ID strictly from `default_web_client_id` generated from
 *   the active project's `app/google-services.json` (zero hardcoded credentials).
 * - Uses a fresh SHA-256 hashed cryptographic nonce per sign-in request.
 * - Enforces `FirebaseUser.isEmailVerified == true` on sign-in and session restoration;
 *   unverified accounts are immediately signed out and rejected.
 * - Never resets, alters, or exposes AES-256-GCM DEKs or Android Keystore master keys.
 * - Never logs ID tokens, credentials, nonces, emails, or PII.
 */
class FirebaseGoogleAuthRepository(
    private val appContext: Context,
    private val authProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    }
) : GoogleAuthDataSource {

    private val secureRandom = SecureRandom()

    override fun currentUserSnapshot(): AuthUserSnapshot? {
        val user = authProvider()?.currentUser ?: return null
        return user.toSnapshot()
    }

    override suspend fun signInWithGoogle(activityContext: Context): GoogleAuthResult {
        val auth = authProvider()
            ?: return GoogleAuthResult.Error(
                "Firebase Authentication is not configured for this build. Install the vaultledger-1 google-services.json file and rebuild."
            )

        val webClientId = resolveDefaultWebClientId(appContext)
            ?: return GoogleAuthResult.Error(
                "Google Sign-In is not configured yet. Enable the Google provider in Firebase Console for vaultledger-1 and update app/google-services.json."
            )

        return try {
            val resolvedActivityContext = activityContext.findActivity() ?: activityContext
            val credentialManager = CredentialManager.create(resolvedActivityContext)
            val googleOption = GetSignInWithGoogleOption.Builder(webClientId)
                .setNonce(generateHashedNonce())
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            val response = credentialManager.getCredential(
                request = request,
                context = resolvedActivityContext
            )

            val credential = response.credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                return GoogleAuthResult.Error("Unsupported credential returned by Google Sign-In.")
            }

            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val idToken = googleIdTokenCredential.idToken
            if (idToken.isBlank()) {
                return GoogleAuthResult.Error("Google Sign-In did not return a valid identity token.")
            }

            val firebaseCredential = GoogleAuthProvider.getCredential(idToken, null)
            val authResult = auth.signInWithCredential(firebaseCredential).await()
            val user = authResult.user
                ?: return GoogleAuthResult.Error("Google Sign-In did not return an authenticated user.")

            // Reload profile and force-refresh ID token to verify email_verified and valid claims
            runCatching { user.reload().await() }
            val verifiedUser = auth.currentUser ?: user
            if (!verifiedUser.isEmailVerified) {
                signOutInternal(auth)
                return GoogleAuthResult.UnverifiedAccount(UNVERIFIED_ACCOUNT_MESSAGE)
            }

            verifiedUser.getIdToken(true).await()
            GoogleAuthResult.Success(verifiedUser.toSnapshot())
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            GoogleAuthResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleAuthResult.Error(
                "No Google account is available on this device. Add a Google account in device settings and try again."
            )
        } catch (e: GoogleIdTokenParsingException) {
            logAuthFailure("GoogleIdTokenParsingException")
            GoogleAuthResult.Error("Invalid Google credential received. Please try signing in again.")
        } catch (e: GetCredentialException) {
            logAuthFailure(e::class.java.simpleName)
            GoogleAuthResult.Error(
                "Google Sign-In could not be completed. Verify Google Play Services and try again."
            )
        } catch (e: Exception) {
            mapFirebaseException(e)
        }
    }

    override suspend fun reloadAndRefreshSession(): GoogleAuthResult {
        val auth = authProvider()
            ?: return GoogleAuthResult.Error(
                message = "Firebase Authentication is not configured.",
                isSessionExpired = false
            )
        val user = auth.currentUser
            ?: return GoogleAuthResult.Error(
                message = "Your session has expired. Please sign in with Google again.",
                isSessionExpired = true
            )

        return try {
            user.reload().await()
            val refreshedUser = auth.currentUser
                ?: return GoogleAuthResult.Error(
                    message = "Your session has expired. Please sign in with Google again.",
                    isSessionExpired = true
                )
            if (!refreshedUser.isEmailVerified) {
                signOutInternal(auth)
                return GoogleAuthResult.UnverifiedAccount(UNVERIFIED_ACCOUNT_MESSAGE)
            }
            refreshedUser.getIdToken(true).await()
            GoogleAuthResult.Success(refreshedUser.toSnapshot())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapFirebaseException(e)
        }
    }

    override suspend fun signOut() {
        val auth = authProvider()
        signOutInternal(auth)
    }

    private suspend fun signOutInternal(auth: FirebaseAuth?) = withContext(NonCancellable) {
        runCatching { auth?.signOut() }
        runCatching {
            CredentialManager.create(appContext)
                .clearCredentialState(ClearCredentialStateRequest())
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun generateHashedNonce(): String {
        val rawBytes = ByteArray(32)
        secureRandom.nextBytes(rawBytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(rawBytes)
        rawBytes.fill(0)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun mapFirebaseException(e: Exception): GoogleAuthResult {
        val errorCode = (e as? FirebaseAuthException)?.errorCode
        logAuthFailure(errorCode ?: e::class.java.simpleName)

        return when {
            e is FirebaseNetworkException -> GoogleAuthResult.Error(
                message = "Network error. Check your internet connection and try again.",
                isSessionExpired = false
            )

            e is FirebaseAuthInvalidUserException ||
                errorCode == "ERROR_USER_DISABLED" ||
                errorCode == "ERROR_USER_NOT_FOUND" ||
                errorCode == "ERROR_USER_TOKEN_EXPIRED" ||
                errorCode == "ERROR_INVALID_USER_TOKEN" -> GoogleAuthResult.Error(
                message = "Your Google session has expired or is no longer valid. Please sign in again.",
                isSessionExpired = true
            )

            e is FirebaseAuthInvalidCredentialsException ||
                errorCode == "ERROR_INVALID_CREDENTIAL" -> GoogleAuthResult.Error(
                message = "Google credentials were invalid or expired. Please try signing in again.",
                isSessionExpired = true
            )

            errorCode == "ERROR_OPERATION_NOT_ALLOWED" -> GoogleAuthResult.Error(
                message = "Google Sign-In is not enabled for this Firebase project yet.",
                isSessionExpired = false
            )

            errorCode == "ERROR_TOO_MANY_REQUESTS" -> GoogleAuthResult.Error(
                message = "Too many sign-in attempts. Please wait a moment and try again.",
                isSessionExpired = false
            )

            else -> GoogleAuthResult.Error(
                message = "Authentication failed. Please try signing in with Google again.",
                isSessionExpired = false
            )
        }
    }

    private fun FirebaseUser.toSnapshot(): AuthUserSnapshot = AuthUserSnapshot(
        uid = uid,
        email = email.orEmpty(),
        displayName = displayName?.trim().takeIf { !it.isNullOrBlank() }
            ?: email?.substringBefore('@')?.replaceFirstChar { it.uppercase() }
            ?: "Vault Member",
        isEmailVerified = isEmailVerified
    )

    private fun logAuthFailure(code: String) {
        runCatching {
            Log.w(TAG, "Google authentication failed (code=$code)")
        }
    }

    companion object {
        private const val TAG = "VaultGoogleAuth"

        const val UNVERIFIED_ACCOUNT_MESSAGE =
            "Access denied: your Google account must have a verified email address to open VaultLedger."

        internal fun resolveDefaultWebClientId(context: Context): String? {
            val resId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            if (resId == 0) return null
            return runCatching { context.getString(resId).trim() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() && it.endsWith(".apps.googleusercontent.com") }
        }
    }
}
