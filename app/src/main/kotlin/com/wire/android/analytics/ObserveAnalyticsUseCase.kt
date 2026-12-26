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
package com.wire.android.analytics

import com.wire.android.datastore.GlobalDataStore
import com.wire.android.datastore.UserDataStoreProvider
import com.wire.android.feature.analytics.model.AnalyticsProfileProperties
import com.wire.android.feature.analytics.model.AnalyticsResult
import com.wire.android.util.isHostValidForAnalytics
import com.wire.kalium.logic.data.analytics.AnalyticsIdentifierResult
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.analytics.AnalyticsContactsData
import com.wire.kalium.logic.feature.analytics.AnalyticsIdentifierManager
import com.wire.kalium.logic.feature.user.SelfServerConfigUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@Suppress("LongParameterList")
class ObserveAnalyticsUseCase(
    private val getAnalyticsContactsData: suspend (UserId) -> AnalyticsContactsData,
    private val observeTrackingIdentifier: suspend (UserId) -> Flow<AnalyticsIdentifierResult>,
    private val identifierManager: (UserId) -> AnalyticsIdentifierManager,
    private val userDataStoreProvider: UserDataStoreProvider,
    private val globalDataStore: GlobalDataStore,
    private val currentBackend: suspend (UserId) -> SelfServerConfigUseCase.Result,
) {
    fun forAccount(userId: UserId): Flow<AnalyticsResult<AnalyticsIdentifierManager>> = flow {
        emitAll(
            userDataStoreProvider.getOrCreate(userId).isAnonymousUsageDataEnabled()
                .distinctUntilChanged()
                .flatMapLatest { enabled ->
                    if (enabled && isEligibleBackend(userId)) observeEligibleAccount(userId) else flowOf(disabled)
                }
        )
    }

    fun forRegistration(): Flow<AnalyticsResult<AnalyticsIdentifierManager>> =
        globalDataStore.isAnonymousRegistrationEnabled().distinctUntilChanged().map { enabled ->
            if (enabled) {
                disabled.copy(
                    identifierResult = AnalyticsIdentifierResult.RegistrationIdentifier(
                        globalDataStore.getOrCreateAnonymousRegistrationTrackId()
                    )
                )
            } else {
                disabled
            }
        }

    private suspend fun isEligibleBackend(userId: UserId): Boolean =
        when (val backend = currentBackend(userId)) {
            is SelfServerConfigUseCase.Result.Success -> backend.serverLinks.isHostValidForAnalytics()
            is SelfServerConfigUseCase.Result.Failure -> false
        }

    private suspend fun observeEligibleAccount(userId: UserId): Flow<AnalyticsResult<AnalyticsIdentifierManager>> =
        observeTrackingIdentifier(userId).map { identifier ->
            AnalyticsResult(
                identifierResult = identifier,
                profileProperties = {
                    val contacts = getAnalyticsContactsData(userId)
                    AnalyticsProfileProperties(
                        isTeamMember = contacts.isTeamMember,
                        teamId = contacts.teamId,
                        contactsAmount = contacts.contactsSize,
                        teamMembersAmount = contacts.teamSize,
                        isEnterprise = contacts.isEnterprise,
                    )
                },
                manager = identifierManager(userId),
            )
        }

    private val disabled = AnalyticsResult<AnalyticsIdentifierManager>(
        identifierResult = AnalyticsIdentifierResult.Disabled,
        profileProperties = { AnalyticsProfileProperties(false, null, null, null, null) },
        manager = null,
    )
}
