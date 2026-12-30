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
package com.wire.android.feature.analytics

import android.content.Context
import com.wire.android.feature.analytics.handler.AnalyticsMigrationHandler
import com.wire.android.feature.analytics.handler.AnalyticsPropagationHandler
import com.wire.android.feature.analytics.model.AnalyticsEvent
import com.wire.android.feature.analytics.model.AnalyticsResult
import com.wire.android.feature.analytics.model.AnalyticsSettings
import com.wire.kalium.logic.data.analytics.AnalyticsIdentifierResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Suppress("LongParameterList")
internal class SessionAnalytics<T>(
    private val context: Context,
    private val settings: AnalyticsSettings,
    session: AnalyticsSession<T>,
    foreground: Flow<Boolean>,
    parentScope: CoroutineScope,
    migrationHandler: AnalyticsMigrationHandler<T>,
    propagationHandler: AnalyticsPropagationHandler<T>,
) {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val recorder = session.recorder
    private val mutex = Mutex()
    private val initialSettings = CompletableDeferred<Boolean>(job)
    private var isForeground = false
    private var hasOpenSession = false

    @Volatile
    var isEnabled: Boolean = false
        private set

    init {
        scope.launch {
            session.results.distinctUntilChangedBy { (it.identifierResult as? AnalyticsIdentifierResult.Enabled)?.identifier }
                .collectLatest { result ->
                    val identifier = result.identifierResult
                    val update = applySettings(result)
                    val manager = result.manager ?: return@collectLatest
                    when {
                        update == TrackingIdentifierUpdate.Merged -> migrationHandler.migrate(manager)
                        update == TrackingIdentifierUpdate.Applied && identifier is AnalyticsIdentifierResult.NonExistingIdentifier ->
                            propagationHandler.propagate(manager, identifier.identifier)
                    }
                }
        }.invokeOnCompletion { initialSettings.cancel() }
        scope.launch {
            foreground.collect {
                mutex.withLock {
                    isForeground = it
                    updateForegroundSession()
                }
            }
        }
        scope.launch {
            session.events.collect { sendEvent(it) }
        }
    }

    fun sendEvent(event: AnalyticsEvent): Job {
        val settingsWereLoading = !initialSettings.isCompleted
        return scope.launch {
            val initiallyEnabled = initialSettings.await()
            if (settingsWereLoading && !initiallyEnabled) return@launch
            mutex.withLock {
                if (isEnabled) recorder.sendEvent(event)
            }
        }
    }

    fun recordFinalEventAndStop(event: AnalyticsEvent): Job = scope.launch {
        initialSettings.await()
        mutex.withLock {
            if (!isEnabled) return@withLock

            recorder.sendEvent(event)
            isEnabled = false
            updateForegroundSession()
            recorder.attemptToSendStoredRequests()
            // Stopping keeps requests that Countly has yet to send.
            recorder.stop()
        }
    }

    fun recordView(screen: String) {
        scope.launch {
            mutex.withLock {
                if (isEnabled && isForeground) recorder.recordView(screen)
            }
        }
    }

    fun stopView(screen: String) {
        scope.launch {
            mutex.withLock {
                if (isEnabled && isForeground) recorder.stopView(screen)
            }
        }
    }

    suspend fun close() {
        job.cancelAndJoin()
        if (hasOpenSession) recorder.endSession()
        recorder.stop()
    }

    private suspend fun applySettings(result: AnalyticsResult<T>): TrackingIdentifierUpdate {
        val identifier = result.identifierResult
        if (identifier !is AnalyticsIdentifierResult.Enabled) {
            return mutex.withLock {
                isEnabled = false
                hasOpenSession = false
                recorder.halt()
                initialSettings.complete(false)
                TrackingIdentifierUpdate.Failed
            }
        }

        val properties = result.profileProperties()
        return mutex.withLock {
            if (hasOpenSession) recorder.endSession()
            hasOpenSession = false
            recorder.configure(context, settings)
            val update = recorder.setTrackingIdentifier(
                identifier = identifier.identifier,
                merge = identifier is AnalyticsIdentifierResult.MigrationIdentifier,
            )
            isEnabled = update != TrackingIdentifierUpdate.Failed
            if (isEnabled) recorder.setProfileProperties(properties)
            initialSettings.complete(isEnabled)
            updateForegroundSession()
            update
        }
    }

    private fun updateForegroundSession() {
        val shouldOpen = isEnabled && isForeground
        if (shouldOpen == hasOpenSession) return
        if (shouldOpen) recorder.beginSession() else recorder.endSession()
        hasOpenSession = shouldOpen
    }
}
