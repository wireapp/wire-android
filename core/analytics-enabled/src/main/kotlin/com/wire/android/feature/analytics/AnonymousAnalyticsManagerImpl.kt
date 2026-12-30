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
import com.wire.android.feature.analytics.model.AnalyticsSettings
import com.wire.kalium.logic.data.user.UserId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object AnonymousAnalyticsManagerImpl : AnonymousAnalyticsManager by
    SessionAnalyticsManager(CoroutineScope(SupervisorJob() + Dispatchers.IO))

internal class SessionAnalyticsManager(
    private val scope: CoroutineScope,
    private val trackViews: Boolean = false
) : AnonymousAnalyticsManager {

    private data class ActiveAccount(val userId: UserId?)

    private val selectedAccount = MutableStateFlow<ActiveAccount?>(null)
    private val sessions = MutableStateFlow<Map<UserId?, SessionAnalytics<*>>?>(null)

    override fun <T> init(
        context: Context,
        analyticsSettings: AnalyticsSettings,
        validAccounts: Flow<Set<UserId>>,
        activeAccount: Flow<UserId?>,
        appVisible: Flow<Boolean>,
        sessionFactory: (UserId?) -> AnalyticsSession<T>,
        migrationHandler: AnalyticsMigrationHandler<T>,
        propagationHandler: AnalyticsPropagationHandler<T>,
    ) {
        scope.launch {
            activeAccount.collect { selectedAccount.value = ActiveAccount(it) }
        }
        scope.launch {
            validAccounts.distinctUntilChanged().collect { accounts ->
                val targets = accounts + null // The registration recorder has its own identity.
                val existing = sessions.value.orEmpty()
                sessions.value = targets.associateWith { userId ->
                    existing[userId] ?: SessionAnalytics(
                        context = context,
                        settings = analyticsSettings,
                        session = sessionFactory(userId),
                        foreground = combine(selectedAccount.filterNotNull(), appVisible) { account, visible ->
                            visible && account.userId == userId
                        }.distinctUntilChanged(),
                        parentScope = scope,
                        migrationHandler = migrationHandler,
                        propagationHandler = propagationHandler,
                    )
                }
                existing.filterKeys { it !in targets }.values.forEach { it.close() }
            }
        }
    }

    override fun sendEvent(event: AnalyticsEvent) {
        val account = selectedAccount.value
        if (account == null) {
            scope.launch {
                selectedAccount.filterNotNull().first().userId?.let { sendEventTo(it, event) }
            }
        } else {
            account.userId?.let { sendEventTo(it, event) }
        }
    }

    override fun sendEvent(userId: UserId, event: AnalyticsEvent) {
        sendEventTo(userId, event)
    }

    override suspend fun sendRegistrationEvent(event: AnalyticsEvent) {
        sessions.filterNotNull().first()[null]?.sendEvent(event)?.join()
    }

    override suspend fun completeRegistration() {
        val registration = sessions.filterNotNull().first()[null]
        registration?.recordFinalEventAndStop(AnalyticsEvent.RegistrationPersonalAccount.CreationCompleted)?.join()
    }

    private fun sendEventTo(userId: UserId, event: AnalyticsEvent) {
        val currentSessions = sessions.value
        if (currentSessions == null) {
            scope.launch {
                sessions.filterNotNull().first()[userId]?.sendEvent(event)
            }
        } else {
            currentSessions[userId]?.sendEvent(event)
        }
    }

    private fun selectedSession(): SessionAnalytics<*>? = selectedAccount.value?.let { sessions.value?.get(it.userId) }

    override fun isAnalyticsInitialized(): Boolean = selectedSession()?.isEnabled == true

    override fun recordView(screen: String) {
        if (trackViews) selectedSession()?.recordView(screen.convertToCamelCase())
    }

    override fun stopView(screen: String) {
        if (trackViews) selectedSession()?.stopView(screen.convertToCamelCase())
    }
}
