package com.wire.android.ui.debug

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wire.android.WireApplication
import com.wire.android.feature.StartPersistentWebsocketIfNecessaryUseCase
import com.wire.android.services.BackgroundApiRestart
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.feature.server.UpdateApiVersionsUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class StartServiceReceiverTest {
    @Test
    fun schedulesRestartAfterFinishingThePackageReplacementBroadcastWhenApiChanges() = verifyUpdate(
        result = UpdateApiVersionsUseCase.Result.Changed,
        expectRestart = true
    )

    @Test
    fun restoresTheSocketWithoutRestartingWhenApiIsUnchanged() = verifyUpdate(result = UpdateApiVersionsUseCase.Result.Unchanged)

    @Test
    fun restoresTheSocketWithoutRestartingWhenApiRefreshTimesOut() = verifyUpdate(result = null)

    private fun verifyUpdate(result: UpdateApiVersionsUseCase.Result?, expectRestart: Boolean = false) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val context = mockk<Context>()
            every { context.applicationContext } returns mockk<WireApplication>(relaxed = true)
            val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
            val restart = mockk<BackgroundApiRestart>(relaxed = true)
            val restoreSocket = mockk<StartPersistentWebsocketIfNecessaryUseCase>(relaxed = true)
            val core = mockk<CoreLogic>(relaxed = true)
            coEvery { core.getGlobalScope().updateApiVersions() } coAnswers { result ?: awaitCancellation() }
            val receiver = spyk(StartServiceReceiver()).apply {
                coreLogic = lazyOf(core)
                backgroundApiRestart = restart
                dispatcherProvider = mockk<DispatcherProvider> { every { io() } returns dispatcher }
                startPersistentWebSocketService = restoreSocket
            }
            every { receiver.goAsync() } returns pendingResult

            receiver.onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
            advanceUntilIdle()

            coVerify(exactly = 1) { core.getGlobalScope().updateApiVersions() }
            coVerify(exactly = 1) { restoreSocket() }
            verify(exactly = 1) { pendingResult.finish() }
            verify(exactly = if (expectRestart) 1 else 0) { restart.schedule() }
            if (expectRestart) {
                verifyOrder {
                    pendingResult.finish()
                    restart.schedule()
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
