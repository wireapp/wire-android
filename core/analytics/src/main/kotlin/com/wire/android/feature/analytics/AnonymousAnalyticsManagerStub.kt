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
import kotlinx.coroutines.flow.Flow

open class AnonymousAnalyticsManagerStub : AnonymousAnalyticsManager {

    override fun <T> init(
        context: Context,
        analyticsSettings: AnalyticsSettings,
        validAccounts: Flow<Set<UserId>>,
        activeAccount: Flow<UserId?>,
        appVisible: Flow<Boolean>,
        sessionFactory: (UserId?) -> AnalyticsSession<T>,
        migrationHandler: AnalyticsMigrationHandler<T>,
        propagationHandler: AnalyticsPropagationHandler<T>,
    ) = Unit

    override fun sendEvent(event: AnalyticsEvent) = Unit
    override fun sendEvent(userId: UserId, event: AnalyticsEvent) = Unit
    override suspend fun sendRegistrationEvent(event: AnalyticsEvent) = Unit
    override suspend fun completeRegistration() = Unit
    override fun isAnalyticsInitialized(): Boolean = false
    override fun recordView(screen: String) = Unit
    override fun stopView(screen: String) = Unit
}
