package com.example.auth

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.security.DecryptedExpensePayload
import com.example.security.MasterKeyWrapper
import com.example.security.VaultCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleAuthViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeGoogleAuthDataSource(
        var currentUser: AuthUserSnapshot? = null
    ) : GoogleAuthDataSource {
        var signInResult: GoogleAuthResult = GoogleAuthResult.Cancelled
        var reloadResult: GoogleAuthResult? = null

        var signInCalls = 0
        var reloadCalls = 0
        var signOutCalls = 0

        override fun currentUserSnapshot(): AuthUserSnapshot? = currentUser

        override suspend fun signInWithGoogle(activityContext: Context): GoogleAuthResult {
            signInCalls++
            val result = signInResult
            if (result is GoogleAuthResult.Success && result.user.isEmailVerified) {
                currentUser = result.user
            }
            return result
        }

        override suspend fun reloadAndRefreshSession(): GoogleAuthResult {
            reloadCalls++
            val result = reloadResult ?: currentUser?.let { GoogleAuthResult.Success(it) }
                ?: GoogleAuthResult.Error(
                    message = "Your Google session has expired. Please sign in again.",
                    isSessionExpired = true
                )
            if (result is GoogleAuthResult.Success && result.user.isEmailVerified) {
                currentUser = result.user
            }
            return result
        }

        override suspend fun signOut() {
            signOutCalls++
            currentUser = null
        }
    }

    private class InMemoryMasterKeyWrapper : MasterKeyWrapper {
        override fun wrap(uid: String, plainBytes: ByteArray): String =
            "$uid:" + Base64.encodeToString(plainBytes, Base64.NO_WRAP)

        override fun unwrap(uid: String, encoded: String): ByteArray {
            val prefix = "$uid:"
            require(encoded.startsWith(prefix)) { "UID mismatch in wrapped master key" }
            return Base64.decode(encoded.removePrefix(prefix), Base64.NO_WRAP)
        }
    }

    @Test
    fun `google authentication success transitions cleanly to AuthenticatedVerified`() =
        runTest(testDispatcher) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val verifiedAlice = AuthUserSnapshot(
                uid = "uid_google_alice",
                email = "alice@gmail.com",
                displayName = "Alice",
                isEmailVerified = true
            )
            val repo = FakeGoogleAuthDataSource().apply {
                signInResult = GoogleAuthResult.Success(verifiedAlice)
            }
            val vm = AuthViewModel(authRepository = repo)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)

            vm.signInWithGoogle(context)
            advanceUntilIdle()

            assertEquals(1, repo.signInCalls)
            val session = vm.uiState.value.sessionState
            assertTrue(session is AuthSessionState.AuthenticatedVerified)
            session as AuthSessionState.AuthenticatedVerified
            assertEquals("uid_google_alice", session.uid)
            assertEquals("alice@gmail.com", session.email)
            assertEquals("Alice", session.displayName)
            assertFalse(vm.uiState.value.isSigningIn)
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun `google authentication cancellation returns cleanly to Unauthenticated without error`() =
        runTest(testDispatcher) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val repo = FakeGoogleAuthDataSource().apply {
                signInResult = GoogleAuthResult.Cancelled
            }
            val vm = AuthViewModel(authRepository = repo)
            advanceUntilIdle()

            vm.signInWithGoogle(context)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertFalse(vm.uiState.value.isSigningIn)
            assertNull(vm.uiState.value.errorMessage)
            assertTrue(vm.uiState.value.infoMessage?.contains("cancelled", ignoreCase = true) == true)
        }

    @Test
    fun `invalid or expired credentials reject access and sign out stale sessions`() =
        runTest(testDispatcher) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val staleUser = AuthUserSnapshot(
                uid = "uid_expired",
                email = "expired@gmail.com",
                displayName = "Expired",
                isEmailVerified = true
            )
            // 1. Expired session during cold-start restoration
            val restoreRepo = FakeGoogleAuthDataSource(currentUser = staleUser).apply {
                reloadResult = GoogleAuthResult.Error(
                    message = "Your Google session has expired or is no longer valid. Please sign in again.",
                    isSessionExpired = true
                )
            }
            val restoreVm = AuthViewModel(authRepository = restoreRepo)
            advanceUntilIdle()

            assertTrue(restoreVm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals(1, restoreRepo.signOutCalls)
            assertTrue(restoreVm.uiState.value.errorMessage?.contains("expired", ignoreCase = true) == true)

            // 2. Invalid credential during explicit Google Sign-In attempt
            restoreRepo.signInResult = GoogleAuthResult.Error(
                message = "Google credentials were invalid or expired. Please try signing in again.",
                isSessionExpired = true
            )
            restoreVm.signInWithGoogle(context)
            advanceUntilIdle()

            assertTrue(restoreVm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals(2, restoreRepo.signOutCalls)
            assertTrue(restoreVm.uiState.value.errorMessage?.contains("invalid", ignoreCase = true) == true)
        }

    @Test
    fun `unverified Google account is rejected on both sign-in and session restoration`() =
        runTest(testDispatcher) {
            val context = ApplicationProvider.getApplicationContext<Context>()

            // Case A: Sign-in returns UnverifiedAccount
            val repo = FakeGoogleAuthDataSource().apply {
                signInResult = GoogleAuthResult.UnverifiedAccount(
                    FirebaseGoogleAuthRepository.UNVERIFIED_ACCOUNT_MESSAGE
                )
            }
            val vm = AuthViewModel(authRepository = repo)
            advanceUntilIdle()

            vm.signInWithGoogle(context)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals(1, repo.signOutCalls)
            assertTrue(vm.uiState.value.errorMessage?.contains("verified", ignoreCase = true) == true)

            // Case B: Defense-in-depth — even if repository returned Success with isEmailVerified=false, ViewModel rejects and signs out
            repo.signInResult = GoogleAuthResult.Success(
                AuthUserSnapshot(
                    uid = "uid_unverified",
                    email = "unverified@example.com",
                    displayName = "Unverified",
                    isEmailVerified = false
                )
            )
            vm.signInWithGoogle(context)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals(2, repo.signOutCalls)
            assertTrue(vm.uiState.value.errorMessage?.contains("verified", ignoreCase = true) == true)

            // Case C: Cold-start session restoration with unverified cached user immediately rejects and signs out
            val cachedUnverifiedRepo = FakeGoogleAuthDataSource(
                currentUser = AuthUserSnapshot(
                    uid = "uid_unverified_cached",
                    email = "unverified@example.com",
                    displayName = "Cached Unverified",
                    isEmailVerified = false
                )
            )
            val restoreVm = AuthViewModel(authRepository = cachedUnverifiedRepo)
            advanceUntilIdle()

            assertTrue(restoreVm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals(1, cachedUnverifiedRepo.signOutCalls)
            assertEquals(0, cachedUnverifiedRepo.reloadCalls)
            assertTrue(restoreVm.uiState.value.errorMessage?.contains("verified", ignoreCase = true) == true)
        }

    @Test
    fun `session restoration restores verified user online and offline, and sign-out clears session`() =
        runTest(testDispatcher) {
            val verifiedUser = AuthUserSnapshot(
                uid = "uid_restored",
                email = "restored@gmail.com",
                displayName = "Restored User",
                isEmailVerified = true
            )

            // Online restoration
            val onlineRepo = FakeGoogleAuthDataSource(currentUser = verifiedUser)
            val onlineVm = AuthViewModel(authRepository = onlineRepo)
            advanceUntilIdle()

            assertEquals(1, onlineRepo.reloadCalls)
            assertTrue(onlineVm.uiState.value.sessionState is AuthSessionState.AuthenticatedVerified)

            // Clean sign-out
            onlineVm.signOut("Signed out cleanly.")
            advanceUntilIdle()
            assertEquals(1, onlineRepo.signOutCalls)
            assertTrue(onlineVm.uiState.value.sessionState is AuthSessionState.Unauthenticated)
            assertEquals("Signed out cleanly.", onlineVm.uiState.value.infoMessage)

            // Offline cold start for previously verified account still restores cached local session
            val offlineRepo = FakeGoogleAuthDataSource(currentUser = verifiedUser).apply {
                reloadResult = GoogleAuthResult.Error(
                    message = "Network error.",
                    isSessionExpired = false
                )
            }
            val offlineVm = AuthViewModel(authRepository = offlineRepo)
            advanceUntilIdle()

            assertEquals(0, offlineRepo.signOutCalls)
            assertTrue(offlineVm.uiState.value.sessionState is AuthSessionState.AuthenticatedVerified)
        }

    @Test
    fun `UID isolation and E2EE DEK preservation hold across Google sign-out, account switch, and re-authentication`() =
        runTest(testDispatcher) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val crypto = VaultCryptoManager(
                prefsProvider = {
                    context.getSharedPreferences("google_auth_e2ee_preservation_test", Context.MODE_PRIVATE)
                },
                masterKeyWrapper = InMemoryMasterKeyWrapper()
            )

            val alice = AuthUserSnapshot("uid_alice_001", "alice@gmail.com", "Alice", isEmailVerified = true)
            val bob = AuthUserSnapshot("uid_bob_002", "bob@gmail.com", "Bob", isEmailVerified = true)

            val repo = FakeGoogleAuthDataSource()
            val vm = AuthViewModel(authRepository = repo)
            advanceUntilIdle()

            // 1. Alice signs in with Google and encrypts a sensitive expense with her per-UID AES-256-GCM DEK
            repo.signInResult = GoogleAuthResult.Success(alice)
            vm.signInWithGoogle(context)
            advanceUntilIdle()
            val aliceSession = vm.uiState.value.sessionState as AuthSessionState.AuthenticatedVerified
            assertEquals(alice.uid, aliceSession.uid)

            val alicePayload = DecryptedExpensePayload(
                merchant = "Confidential Medical Clinic",
                amountCents = 42500L,
                note = "Annual checkup",
                paymentMethod = "Card"
            )
            val aliceCiphertext = crypto.encryptExpense(aliceSession.uid, alicePayload)
            val aliceKeyHexBefore = crypto.exportRecoveryKeyHex(aliceSession.uid)
            val aliceFingerprintBefore = crypto.getKeyFingerprint(aliceSession.uid)
            assertNotNull(aliceKeyHexBefore)
            assertTrue(aliceCiphertext.startsWith("v1:"))

            // 2. Alice signs out -> Bob signs in with Google (strict UID isolation)
            vm.signOut()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)

            repo.signInResult = GoogleAuthResult.Success(bob)
            vm.signInWithGoogle(context)
            advanceUntilIdle()
            val bobSession = vm.uiState.value.sessionState as AuthSessionState.AuthenticatedVerified
            assertEquals(bob.uid, bobSession.uid)

            // Bob gets an isolated DEK and CANNOT decrypt Alice's ciphertext
            val bobKeyHex = crypto.exportRecoveryKeyHex(bobSession.uid)
            assertNotEquals(aliceKeyHexBefore, bobKeyHex)
            assertNotEquals(aliceFingerprintBefore, crypto.getKeyFingerprint(bobSession.uid))
            assertNull(crypto.decryptExpense(bobSession.uid, aliceCiphertext))

            // 3. Bob signs out -> Alice signs back in with Google
            vm.signOut()
            advanceUntilIdle()
            repo.signInResult = GoogleAuthResult.Success(alice)
            vm.signInWithGoogle(context)
            advanceUntilIdle()
            val aliceRestoredSession = vm.uiState.value.sessionState as AuthSessionState.AuthenticatedVerified
            assertEquals(alice.uid, aliceRestoredSession.uid)

            // Alice's DEK is preserved untouched and decrypts her original expense cleanly!
            assertEquals(aliceKeyHexBefore, crypto.exportRecoveryKeyHex(aliceRestoredSession.uid))
            assertEquals(aliceFingerprintBefore, crypto.getKeyFingerprint(aliceRestoredSession.uid))
            val decrypted = crypto.decryptExpense(aliceRestoredSession.uid, aliceCiphertext)
            assertNotNull(decrypted)
            assertEquals(alicePayload, decrypted)
        }
}
