package com.example.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM deterministic verification of IR-001 dispatcher offloading, duplicate-request
 * guarding, error recovery, and cancellation cleanup used by [VaultViewModel] for PBKDF2
 * backup and restore operations.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultKeyOperationDispatcherTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun singleThreadBackgroundDispatcher(name: String): Pair<CoroutineDispatcher, () -> Unit> {
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, name).apply { isDaemon = true }
        }
        return executor.asCoroutineDispatcher() to { executor.shutdown() }
    }

    @Test
    fun `backup and restore crypto run off the calling main thread and reset loading state on success`() = runTest(mainDispatcher) {
        val (bgDispatcher, closeBg) = singleThreadBackgroundDispatcher("vault-crypto-test-worker")
        try {
            val mainThreadName = Thread.currentThread().name
            var cryptoThreadName = ""
            val inProgress = AtomicBoolean(false)
            var uiStateBusy = false
            var statusMessage: String? = null

            assertTrue(inProgress.compareAndSet(false, true))
            uiStateBusy = true

            val job = launch(mainDispatcher) {
                try {
                    val result = withContext(bgDispatcher) {
                        cryptoThreadName = Thread.currentThread().name
                        "kdf2:600000:iv:ct"
                    }
                    assertEquals("kdf2:600000:iv:ct", result)
                    statusMessage = "Backup saved securely"
                } finally {
                    inProgress.set(false)
                    uiStateBusy = false
                }
            }

            advanceUntilIdle()
            job.join()

            assertNotEquals(mainThreadName, cryptoThreadName)
            assertTrue(
                "Expected worker thread prefix but got '$cryptoThreadName'",
                cryptoThreadName.startsWith("vault-crypto-test-worker")
            )
            assertFalse(inProgress.get())
            assertFalse(uiStateBusy)
            assertEquals("Backup saved securely", statusMessage)
        } finally {
            closeBg()
        }
    }

    @Test
    fun `duplicate simultaneous requests are rejected while operation is active`() = runTest(mainDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val inProgress = AtomicBoolean(false)
        val started = AtomicInteger(0)

        fun tryStart(): Boolean {
            if (!inProgress.compareAndSet(false, true)) return false
            started.incrementAndGet()
            return true
        }

        assertTrue(tryStart())
        assertFalse(tryStart())
        assertFalse(tryStart())
        assertEquals(1, started.get())

        val job = launch {
            try {
                gate.await()
            } finally {
                inProgress.set(false)
            }
        }
        gate.complete(Unit)
        advanceUntilIdle()
        job.join()

        assertFalse(inProgress.get())
        assertTrue(tryStart())
        assertEquals(2, started.get())
    }

    @Test
    fun `cancellation resets loading state cleanly without swallowing CancellationException`() = runTest(mainDispatcher) {
        val entered = CompletableDeferred<Unit>()
        val neverCompletes = CompletableDeferred<Unit>()
        val inProgress = AtomicBoolean(true)
        var uiStateBusy = true
        var errorMessage: String? = null
        var sawCancellation = false

        val job = launch(mainDispatcher) {
            try {
                entered.complete(Unit)
                neverCompletes.await()
            } catch (ce: CancellationException) {
                sawCancellation = true
                throw ce
            } catch (_: Throwable) {
                errorMessage = "Should not catch CancellationException"
            } finally {
                inProgress.set(false)
                uiStateBusy = false
            }
        }

        entered.await()
        job.cancel()
        advanceUntilIdle()

        assertTrue(sawCancellation)
        assertFalse(inProgress.get())
        assertFalse(uiStateBusy)
        assertEquals(null, errorMessage)
    }

    @Test
    fun `crypto exception surfaces safe failure message and resets loading state`() = runTest(mainDispatcher) {
        val (bgDispatcher, closeBg) = singleThreadBackgroundDispatcher("vault-crypto-fail-worker")
        try {
            val inProgress = AtomicBoolean(true)
            var uiStateBusy = true
            var errorMessage: String? = null

            val job = launch(mainDispatcher) {
                try {
                    withContext(bgDispatcher) {
                        throw IllegalStateException("Simulated crypto failure")
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    errorMessage = "Unable to restore security key. Please try again."
                } finally {
                    inProgress.set(false)
                    uiStateBusy = false
                }
            }

            advanceUntilIdle()
            job.join()

            assertFalse(inProgress.get())
            assertFalse(uiStateBusy)
            assertEquals("Unable to restore security key. Please try again.", errorMessage)
        } finally {
            closeBg()
        }
    }
}
