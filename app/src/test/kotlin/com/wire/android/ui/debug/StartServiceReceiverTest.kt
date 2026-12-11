package com.wire.android.ui.debug

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import com.wire.android.WireApplication
import com.wire.android.services.RestartService
import com.wire.android.ui.RestartActivity
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.feature.server.UpdateApiVersionsUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class StartServiceReceiverTest {
    private val manager = mockk<ActivityManager>()
    private val context = mockk<Context>(relaxed = true)
    private val receiver = StartServiceReceiver()

    init {
        every { context.packageName } returns PACKAGE
        every { context.getSystemService(Context.ACTIVITY_SERVICE) } returns manager
        every { context.packageManager.getPackageInfo(PACKAGE, 0) } returns PackageInfo().apply { lastUpdateTime = UPDATE_TIME }
    }

    @Test
    fun reopensForegroundOrVisibleAppKilledByCurrentUpdate() {
        for (importance in listOf(RunningAppProcessInfo.IMPORTANCE_FOREGROUND, RunningAppProcessInfo.IMPORTANCE_VISIBLE)) {
            history(exit(importance = importance))
            assertTrue(receiver.wasVisibleBeforeUpdate(context))
        }
    }

    @Test
    fun doesNotTreatForegroundServiceAsVisibleUi() {
        history(exit(importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE))
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
    }

    @Test
    fun reopensAppOpenedAfterUpdateWhileRestartIsBeingPrepared() = verifyRestartAfterBackgroundUpdate(openApp = true)

    @Test
    @Config(sdk = [33])
    fun reopensAppOpenedAfterUpdateWithoutExitHistorySupport() = verifyRestartAfterBackgroundUpdate(openApp = true)

    @Test
    fun doesNotReopenAppThatRemainsInBackgroundDuringRestart() = verifyRestartAfterBackgroundUpdate(openApp = false)

    @Test
    fun skipsApiRefreshAndRestartWhenAppIsAlreadyOpen() = verifyRestartAfterBackgroundUpdate(openApp = true, alreadyOpen = true)

    @Test
    fun reopensAppOpenedWhileFetchingApiVersion() = verifyRestartAfterBackgroundUpdate(openApp = true, openDuringRefresh = true)

    @Test
    fun stillRestartsIfRestartActivityDoesNotBecomeVisible() =
        verifyRestartAfterBackgroundUpdate(openApp = true, activityReady = false)

    @Test
    fun doesNotReopenIfUserLeavesWhileRestartActivityIsOpening() =
        verifyRestartAfterBackgroundUpdate(openApp = true, activityReady = false, leavesDuringActivityLaunch = true)

    @Test
    fun restartsAfterSyncShutdownTimesOut() = verifyRestartAfterInterruptedShutdown { awaitCancellation() }

    @Test
    fun restartsAfterReceiverTimesOutDuringNonCancellableShutdown() = verifyRestartAfterInterruptedShutdown {
        withContext(NonCancellable) { delay(10_000) }
    }

    @Test
    fun restartsAfterSyncShutdownThrows() = verifyRestartAfterInterruptedShutdown {
        error("Sync shutdown failed")
    }

    @Test
    fun restartsAfterSyncShutdownIsCancelled() = verifyRestartAfterInterruptedShutdown {
        throw CancellationException("Sync shutdown cancelled")
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun verifyRestartAfterInterruptedShutdown(shutdown: suspend () -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        mockkObject(RestartService.Companion, ProcessLifecycleOwner.Companion)
        try {
            history(exit(importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE))
            val owner = mockk<LifecycleOwner>()
            val lifecycle = LifecycleRegistry.createUnsafe(owner)
            every { owner.lifecycle } returns lifecycle
            lifecycle.currentState = Lifecycle.State.CREATED
            every { ProcessLifecycleOwner.get() } returns owner
            val application = mockk<WireApplication>(relaxed = true)
            every { context.applicationContext } returns application
            val core = mockk<CoreLogic>(relaxed = true)
            val restart = mockk<RestartService.PreparedRestart>()
            val pendingResult = mockk<BroadcastReceiver.PendingResult>()
            val events = mutableListOf<String>()
            every { pendingResult.finish() } answers {
                events.add("broadcast finished")
                Unit
            }
            every { restart.restart(false) } answers {
                events.add("restart requested")
                Unit
            }
            val broadcastReceiver = spyk(StartServiceReceiver())
            every { broadcastReceiver.goAsync() } returns pendingResult
            broadcastReceiver.coreLogic = lazyOf(core)
            broadcastReceiver.dispatcherProvider = mockk {
                every { io() } returns dispatcher
                every { main() } returns dispatcher
            }
            broadcastReceiver.startPersistentWebSocketService = mockk(relaxed = true)
            coEvery { core.getGlobalScope().updateApiVersions() } returns UpdateApiVersionsUseCase.Result.Changed
            coEvery { RestartService.prepareRestart(context) } returns restart
            coEvery { core.stopSyncForRestart() } coAnswers {
                events.add("sync shutdown started")
                shutdown()
            }

            broadcastReceiver.onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            advanceUntilIdle()

            assertEquals(listOf("sync shutdown started", "broadcast finished", "restart requested"), events)
            coVerify(exactly = 1) { core.stopSyncForRestart() }
            verify(exactly = 1) { restart.restart(false) }
            coVerify(exactly = 0) { broadcastReceiver.startPersistentWebSocketService() }
        } finally {
            unmockkObject(RestartService.Companion, ProcessLifecycleOwner.Companion)
            Dispatchers.resetMain()
        }
    }

    private fun verifyRestartAfterBackgroundUpdate(
        openApp: Boolean,
        alreadyOpen: Boolean = false,
        openDuringRefresh: Boolean = false,
        activityReady: Boolean = true,
        leavesDuringActivityLaunch: Boolean = false
    ) = runBlocking {
        history(exit(importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE))
        val owner = mockk<LifecycleOwner>()
        val lifecycle = LifecycleRegistry.createUnsafe(owner)
        every { owner.lifecycle } returns lifecycle
        lifecycle.currentState = if (alreadyOpen) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
        val core = mockk<CoreLogic>(relaxed = true)
        val restart = mockk<RestartService.PreparedRestart>(relaxed = true)
        receiver.coreLogic = lazyOf(core)
        receiver.dispatcherProvider = mockk<DispatcherProvider> {
            every { io() } returns Dispatchers.Unconfined
            every { main() } returns Dispatchers.Unconfined
        }
        receiver.startPersistentWebSocketService = mockk(relaxed = true)
        coEvery { core.getGlobalScope().updateApiVersions() } coAnswers {
            if (openDuringRefresh) lifecycle.currentState = Lifecycle.State.RESUMED
            UpdateApiVersionsUseCase.Result.Changed
        }
        coEvery { core.stopSyncForRestart() } coAnswers {
            // The update began in the background, but the test/user launches the new UI before cleanup completes.
            if (openApp && !openDuringRefresh) lifecycle.currentState = Lifecycle.State.RESUMED
        }
        mockkObject(RestartService.Companion, ProcessLifecycleOwner.Companion, RestartActivity.Companion)
        try {
            every { ProcessLifecycleOwner.get() } returns owner
            coEvery { RestartService.prepareRestart(context) } returns restart
            coEvery { RestartActivity.show(context) } coAnswers {
                if (leavesDuringActivityLaunch) lifecycle.currentState = Lifecycle.State.CREATED
                activityReady
            }
            val intent = Intent(Intent.ACTION_MY_PACKAGE_REPLACED)

            receiver.receive(context, intent)
            verify(exactly = 0) { restart.restart(any()) }
            receiver.restartAfterCleanup(context)

            if (alreadyOpen) {
                coVerify(exactly = 0) { core.getGlobalScope().updateApiVersions() }
                coVerify(exactly = 0) { RestartService.prepareRestart(any()) }
                coVerify(exactly = 0) { core.stopSyncForRestart() }
                verify(exactly = 0) { restart.restart(any()) }
                coVerify(exactly = 1) { receiver.startPersistentWebSocketService() }
            } else {
                coVerify(exactly = 1) { core.getGlobalScope().updateApiVersions() }
                coVerify(exactly = if (openApp) 1 else 0) { RestartActivity.show(context) }
                if (openApp && activityReady) {
                    verify(exactly = 1) { restart.restartWithVisibleActivity() }
                    verify(exactly = 0) { restart.restart(any()) }
                } else {
                    verify(exactly = 1) { restart.restart(reopenApp = openApp && !leavesDuringActivityLaunch) }
                }
            }
        } finally {
            unmockkObject(RestartService.Companion, ProcessLifecycleOwner.Companion, RestartActivity.Companion)
        }
    }

    @Test
    fun ignoresRestartProcessEvenWhenItsExitIsNewer() {
        history(exit(name = "$PACKAGE:restart", time = UPDATE_TIME + 10), exit())
        assertTrue(receiver.wasVisibleBeforeUpdate(context))
    }

    @Test
    fun doesNotReuseOlderUpdateExitWhenMainProcessHasExitedAgain() {
        history(exit(), exit(time = UPDATE_TIME + 10, reason = ApplicationExitInfo.REASON_CRASH))
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
    }

    @Test
    fun ignoresExitFromEarlierUpdate() {
        history(exit(time = UPDATE_TIME - 300_000))
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
    }

    @Test
    fun skipsUiWhenHistoryIsMissingOrUnavailable() {
        history()
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
        every { manager.getHistoricalProcessExitReasons(PACKAGE, 0, 0) } throws SecurityException()
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
    }

    @Test
    @Config(sdk = [33])
    fun doesNotQueryHistoryOnOlderAndroid() {
        assertFalse(receiver.wasVisibleBeforeUpdate(context))
        verify(exactly = 0) { manager.getHistoricalProcessExitReasons(any(), any(), any()) }
    }

    private fun history(vararg exits: ApplicationExitInfo) {
        every { manager.getHistoricalProcessExitReasons(PACKAGE, 0, 0) } returns exits.toList()
    }

    private fun exit(
        name: String = PACKAGE,
        time: Long = UPDATE_TIME - 100,
        reason: Int = ApplicationExitInfo.REASON_PACKAGE_UPDATED,
        importance: Int = RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    ): ApplicationExitInfo = mockk {
        every { processName } returns name
        every { timestamp } returns time
        every { getReason() } returns reason
        every { getImportance() } returns importance
    }

    private companion object {
        const val PACKAGE = "com.wire.test"
        const val UPDATE_TIME = 1_000_000L
    }
}
