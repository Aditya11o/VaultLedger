package com.example.auth

import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthReloginSessionTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun immediateReloginWithSameAccountProducesFreshSessionIdAndAwaitsSignOut() = runTest {
        val events = mutableListOf<String>()
        val verifiedUser = AuthUserSnapshot(
            uid = "user_same_uid",
            email = "member@gmail.com",
            displayName = "Member",
            isEmailVerified = true
        )
        var current: AuthUserSnapshot? = null

        val fakeRepo = object : GoogleAuthDataSource {
            override fun currentUserSnapshot(): AuthUserSnapshot? = current

            override suspend fun signInWithGoogle(activityContext: Context): GoogleAuthResult {
                events.add("signIn:start")
                current = verifiedUser
                events.add("signIn:done")
                return GoogleAuthResult.Success(verifiedUser)
            }

            override suspend fun reloadAndRefreshSession(): GoogleAuthResult {
                val user = current ?: return GoogleAuthResult.Error("No session", isSessionExpired = true)
                return GoogleAuthResult.Success(user)
            }

            override suspend fun signOut() {
                events.add("signOut:start")
                delay(50)
                current = null
                events.add("signOut:done")
            }
        }

        val dummyContext: Context = ContextWrapper(null)
        val vm = AuthViewModel(fakeRepo)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.sessionState is AuthSessionState.Unauthenticated)

        // 1. Initial sign-in
        vm.signInWithGoogle(dummyContext)
        advanceUntilIdle()
        val firstSession = vm.uiState.value.sessionState as AuthSessionState.AuthenticatedVerified
        assertEquals("user_same_uid", firstSession.uid)
        assertTrue(firstSession.sessionId > 0L)

        // 2. Sign out and immediately sign back in with the exact same account
        vm.signOut("Signed out cleanly.")
        vm.signInWithGoogle(dummyContext)
        advanceUntilIdle()

        val secondSession = vm.uiState.value.sessionState as AuthSessionState.AuthenticatedVerified
        assertEquals("user_same_uid", secondSession.uid)
        assertTrue(
            "Re-login must increment sessionId so ViewModels are freshly recreated",
            secondSession.sessionId > firstSession.sessionId
        )

        // 3. Verify signOut fully completed before the second signIn started
        val signOutDoneIdx = events.indexOf("signOut:done")
        val secondSignInStartIdx = events.lastIndexOf("signIn:start")
        assertTrue(
            "Expected signOut:done before second signIn:start, events=$events",
            signOutDoneIdx in 0 until secondSignInStartIdx
        )
    }
}
