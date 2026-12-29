/*
 * Wire
 * Copyright (C) 2024 Wire Swiss GmbH
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see http://www.gnu.org/licenses/.
 */

package com.wire.android.services

import android.content.Context
import androidx.annotation.MainThread
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.wire.android.appLogger
import com.wire.android.di.ApplicationContext
import com.wire.android.di.ApplicationScope
import com.wire.android.di.KaliumCoreLogic
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.CoreLogic
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@SingleIn(AppScope::class)
class BackgroundApiRestart @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    @KaliumCoreLogic private val coreLogic: Lazy<CoreLogic>,
    private val dispatcherProvider: DispatcherProvider,
) {
    private var restartJob: Job? = null

    @MainThread
    fun schedule() {
        if (restartJob?.isActive == true) return
        restartJob = scope.launch(dispatcherProvider.main()) {
            awaitAndRestart(ProcessLifecycleOwner.get().lifecycle, CallService.serviceState)
        }
    }

    @MainThread
    internal suspend fun awaitAndRestart(lifecycle: Lifecycle, callState: StateFlow<CallService.ServiceState>) {
        combine(lifecycle.currentStateFlow, callState, ::canRestart)
            .distinctUntilChanged()
            .first { eligible ->
                eligible && canRestart(lifecycle.currentState, callState.value) && restartIfStillEligible(lifecycle, callState)
            }
    }

    private fun canRestart(state: Lifecycle.State, callState: CallService.ServiceState): Boolean =
        !state.isAtLeast(Lifecycle.State.STARTED) && callState == CallService.ServiceState.NOT_STARTED

    private suspend fun restartIfStillEligible(lifecycle: Lifecycle, callState: StateFlow<CallService.ServiceState>): Boolean {
        val restart = try {
            RestartService.prepareRestart(context)
        } catch (exception: IllegalStateException) {
            appLogger.w("$TAG: Restart service unavailable", exception)
            null
        } catch (exception: SecurityException) {
            appLogger.w("$TAG: Android rejected the restart service", exception)
            null
        } ?: return false

        // The helper may have taken time to start. Check again before stopping sync, which cannot be undone.
        return if (canRestart(lifecycle.currentState, callState.value)) {
            stopSyncAndRestart(restart, lifecycle)
            true
        } else {
            RestartService.cancelPreparation(context)
            false
        }
    }

    private suspend fun stopSyncAndRestart(restart: RestartService.PreparedRestart, lifecycle: Lifecycle) {
        try {
            val stopped = withTimeoutOrNull(SYNC_STOP_TIMEOUT_MS) {
                withContext(dispatcherProvider.io()) { coreLogic.value.stopSyncForRestart() }
                true
            } ?: false
            if (!stopped) appLogger.w("$TAG: Sync shutdown timed out")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
            appLogger.e("$TAG: Sync shutdown failed", exception)
        } finally {
            var restartScreenReady = false
            try {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    restartScreenReady = restart.showRestartActivity(context)
                }
            } finally {
                restart.restart(keepRestartActivity = restartScreenReady)
            }
        }
    }

    companion object {
        private const val TAG = "BackgroundApiRestart"
        private const val SYNC_STOP_TIMEOUT_MS = 2_000L
    }
}
