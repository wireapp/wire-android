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

package com.wire.android.ui.debug

import android.content.Context
import android.content.Intent
import com.wire.android.appLogger
import com.wire.android.di.KaliumCoreLogic
import com.wire.android.di.metro.wireApplicationGraph
import com.wire.android.feature.StartPersistentWebsocketIfNecessaryUseCase
import com.wire.android.notification.broadcastreceivers.CoroutineReceiver
import com.wire.android.services.BackgroundApiRestart
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.feature.server.UpdateApiVersionsUseCase
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Restores the persistent WebSocket after boot or an app update, negotiates API versions within the package-replacement broadcast.
 */
class StartServiceReceiver : CoroutineReceiver() {
    @Inject
    lateinit var dispatcherProvider: DispatcherProvider

    @Inject
    lateinit var startPersistentWebSocketService: StartPersistentWebsocketIfNecessaryUseCase

    @Inject
    @KaliumCoreLogic
    lateinit var coreLogic: Lazy<CoreLogic>

    @Inject
    lateinit var backgroundApiRestart: BackgroundApiRestart

    private var restartRequired = false

    override fun onReceive(context: Context, intent: Intent?) {
        context.wireApplicationGraph.inject(this)
        appLogger.i("$TAG: onReceive called with action ${intent?.action}")
        super.onReceive(context, intent)
    }

    // Keep unexpected negotiation/service failures from crashing the broadcast; cancellation still propagates.
    @Suppress("TooGenericExceptionCaught")
    override suspend fun receive(context: Context, intent: Intent): Unit = withContext(dispatcherProvider.io()) {
        restartRequired = false
        try {
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                restartRequired = withTimeoutOrNull(API_REFRESH_TIMEOUT_MS) {
                    coreLogic.value.getGlobalScope().updateApiVersions() == UpdateApiVersionsUseCase.Result.Changed
                } ?: false
            }
            startPersistentWebSocketService()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            appLogger.e("$TAG: Package replacement handling failed", exception)
        }
    }

    override suspend fun onReceiveFinished(context: Context, intent: Intent) {
        if (restartRequired) backgroundApiRestart.schedule()
    }

    companion object {
        const val TAG = "StartServiceReceiver"
        private const val API_REFRESH_TIMEOUT_MS = 4_000L
    }
}
