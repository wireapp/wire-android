package com.wire.android.services

import android.app.Application
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.CoreLogic
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundApiRestartTest {
    private val context = mockk<Context>()
    private val core = mockk<CoreLogic>(relaxed = true)
    private val restart = mockk<RestartService.PreparedRestart>(relaxed = true)
    private val owner = mockk<LifecycleOwner>()
    private val lifecycle = LifecycleRegistry.createUnsafe(owner)
    private val callState = MutableStateFlow(CallService.ServiceState.NOT_STARTED)

    @Before
    fun setUp() {
        every { owner.lifecycle } returns lifecycle
        lifecycle.currentState = Lifecycle.State.CREATED
        mockkObject(RestartService.Companion)
        coEvery { restart.showRestartActivity(context) } returns false
        coEvery { RestartService.prepareRestart(context) } returns restart
        every { RestartService.cancelPreparation(context) } returns Unit
    }

    @After
    fun tearDown() {
        unmockkObject(RestartService.Companion)
    }

    @Test
    fun waitsForWireToGoToTheBackgroundAndForTheCallToEnd() = runTest {
        lifecycle.currentState = Lifecycle.State.STARTED
        callState.value = CallService.ServiceState.FOREGROUND
        startWaiting()
        runCurrent()
        coVerify(exactly = 0) { RestartService.prepareRestart(context) }

        lifecycle.currentState = Lifecycle.State.CREATED
        runCurrent()
        coVerify(exactly = 0) { core.stopSyncForRestart() }

        callState.value = CallService.ServiceState.NOT_STARTED
        advanceUntilIdle()
        coVerifyOrder {
            RestartService.prepareRestart(context)
            core.stopSyncForRestart()
            restart.restart(keepRestartActivity = false)
        }
        coVerify(exactly = 0) { restart.showRestartActivity(context) }
    }

    @Test
    fun abandonsThePreparedRestartIfWireBecomesVisibleAndRetriesAfterItReturnsToTheBackground() = runTest {
        val ready = CompletableDeferred<RestartService.PreparedRestart>()
        coEvery { RestartService.prepareRestart(context) } coAnswers { ready.await() }
        startWaiting()
        runCurrent()

        lifecycle.currentState = Lifecycle.State.STARTED
        ready.complete(restart)
        runCurrent()

        verify(exactly = 1) { RestartService.cancelPreparation(context) }
        coVerify(exactly = 0) { core.stopSyncForRestart() }
        verify(exactly = 0) { restart.restart(any()) }

        lifecycle.currentState = Lifecycle.State.CREATED
        advanceUntilIdle()
        coVerify(exactly = 2) { RestartService.prepareRestart(context) }
        coVerify(exactly = 1) { core.stopSyncForRestart() }
        verify(exactly = 1) { restart.restart(keepRestartActivity = false) }
    }

    @Test
    fun keepsSyncRunningIfTheRestartServiceIsUnavailableAndTriesAgainOnTheNextBackgroundTransition() = runTest {
        coEvery { RestartService.prepareRestart(context) } returnsMany listOf(null, restart)
        startWaiting()
        runCurrent()

        coVerify(exactly = 0) { core.stopSyncForRestart() }
        verify(exactly = 0) { restart.restart(any()) }

        lifecycle.currentState = Lifecycle.State.STARTED
        runCurrent()
        lifecycle.currentState = Lifecycle.State.CREATED
        advanceUntilIdle()
        verify(exactly = 1) { restart.restart(keepRestartActivity = false) }
    }

    @Test
    fun waitsForTheRestartScreenIfWireBecomesVisibleDuringSyncShutdown() = runTest {
        coEvery { restart.showRestartActivity(context) } returns true
        coEvery { core.stopSyncForRestart() } coAnswers { delay(1_800) }
        startWaiting()
        runCurrent()
        coVerify(exactly = 1) { core.stopSyncForRestart() }
        verify(exactly = 0) { restart.restart(any()) }

        lifecycle.currentState = Lifecycle.State.STARTED
        advanceUntilIdle()

        coVerifyOrder {
            core.stopSyncForRestart()
            restart.showRestartActivity(context)
            restart.restart(keepRestartActivity = true)
        }
    }

    @Test
    fun signalsTheRestartEvenIfSyncShutdownTimesOut() = runTest {
        coEvery { core.stopSyncForRestart() } coAnswers { awaitCancellation() }
        startWaiting()
        runCurrent()
        verify(exactly = 0) { restart.restart(any()) }

        advanceUntilIdle()

        coVerifyOrder {
            core.stopSyncForRestart()
            restart.restart(keepRestartActivity = false)
        }
    }

    private fun TestScope.startWaiting() {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = mockk<DispatcherProvider> { every { io() } returns dispatcher }
        val coordinator = BackgroundApiRestart(context, this, lazyOf(core), dispatchers)
        launch { coordinator.awaitAndRestart(lifecycle, callState) }
    }
}
