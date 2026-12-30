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

import app.cash.turbine.test
import com.wire.android.datastore.GlobalDataStore
import com.wire.android.datastore.UserDataStore
import com.wire.android.datastore.UserDataStoreProvider
import com.wire.android.feature.analytics.model.AnalyticsProfileProperties
import com.wire.kalium.common.error.CoreFailure
import com.wire.kalium.logic.configuration.server.CommonApiVersionType
import com.wire.kalium.logic.configuration.server.ServerConfig
import com.wire.kalium.logic.data.analytics.AnalyticsIdentifierResult
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.analytics.AnalyticsContactsData
import com.wire.kalium.logic.feature.analytics.AnalyticsIdentifierManager
import com.wire.kalium.logic.feature.user.SelfServerConfigUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveAnalyticsUseCaseTest {
    @Test
    fun givenAnEligibleAccount_whenOptingInAndOut_thenOnlyThatAccountSettingsDetermineTracking() = runTest {
        val arrangement = Arrangement()
        with(arrangement) {
            useCase.forAccount(userId).test {
                assertEquals(AnalyticsIdentifierResult.Disabled, awaitItem().identifierResult)

                optedIn.value = true
                val result = awaitItem()
                assertEquals(identifier, result.identifierResult)
                assertEquals(identifierManager, result.manager)
                assertEquals(AnalyticsProfileProperties(true, "team", 12, 13, true), result.profileProperties())

                optedIn.value = false
                assertEquals(AnalyticsIdentifierResult.Disabled, awaitItem().identifierResult)

                optedIn.value = true
                assertEquals(identifier, awaitItem().identifierResult)
            }
        }
    }

    @Test
    fun givenTheStagingBackend_whenOptedIn_thenAnalyticsIsEnabled() = runTest {
        val arrangement = Arrangement()
        with(arrangement) {
            optedIn.value = true
            backend = backendWithLinks(ServerConfig.STAGING)
            useCase.forAccount(userId).test {
                assertEquals(identifier, awaitItem().identifierResult)
            }
        }
    }

    @Test
    fun givenACustomBackend_whenOptedIn_thenAnalyticsIsDisabled() = runTest {
        val arrangement = Arrangement()
        with(arrangement) {
            optedIn.value = true
            backend = backendWithLinks(ServerConfig.DUMMY)
            useCase.forAccount(userId).test {
                assertEquals(AnalyticsIdentifierResult.Disabled, awaitItem().identifierResult)
            }
        }
    }

    @Test
    fun givenBackendLookupFails_whenOptedIn_thenAnalyticsIsDisabled() = runTest {
        val arrangement = Arrangement()
        with(arrangement) {
            optedIn.value = true
            backend = SelfServerConfigUseCase.Result.Failure(CoreFailure.Unknown(null))
            useCase.forAccount(userId).test {
                assertEquals(AnalyticsIdentifierResult.Disabled, awaitItem().identifierResult)
            }
        }
    }

    @Test
    fun givenRegistrationConsent_whenObservingRegistration_thenRegistrationIdentifierIsReturned() = runTest {
        val arrangement = Arrangement()
        with(arrangement) {
            useCase.forRegistration().test {
                assertEquals(AnalyticsIdentifierResult.Disabled, awaitItem().identifierResult)
                registrationEnabled.value = true
                val result = awaitItem()
                assertEquals(AnalyticsIdentifierResult.RegistrationIdentifier("registration"), result.identifierResult)
                assertEquals(null, result.manager)
            }
        }
    }

    private class Arrangement {
        val userId = UserId("user", "wire.com")
        val identifier = AnalyticsIdentifierResult.ExistingIdentifier("tracking")
        val identifierManager = mockk<AnalyticsIdentifierManager>()
        val optedIn = MutableStateFlow(false)
        val registrationEnabled = MutableStateFlow(false)
        var backend: SelfServerConfigUseCase.Result = backendWithLinks(ServerConfig.PRODUCTION)

        private val userPrefs = mockk<UserDataStore> {
            coEvery { isAnonymousUsageDataEnabled() } returns optedIn
        }
        private val userDataStoreProvider = mockk<UserDataStoreProvider> {
            every { getOrCreate(userId) } returns userPrefs
        }
        private val globalDataStore = mockk<GlobalDataStore> {
            every { isAnonymousRegistrationEnabled() } returns registrationEnabled
            coEvery { getOrCreateAnonymousRegistrationTrackId() } returns "registration"
        }

        val useCase = ObserveAnalyticsUseCase(
            getAnalyticsContactsData = {
                AnalyticsContactsData("team", 12, 13, isEnterprise = true, isTeamMember = true)
            },
            observeTrackingIdentifier = { flowOf(identifier) },
            identifierManager = { identifierManager },
            userDataStoreProvider = userDataStoreProvider,
            globalDataStore = globalDataStore,
            currentBackend = { backend },
        )

        fun backendWithLinks(links: ServerConfig.Links) = SelfServerConfigUseCase.Result.Success(
            ServerConfig(
                id = "backend",
                links = links,
                metaData = ServerConfig.MetaData(
                    federation = false,
                    commonApiVersion = CommonApiVersionType.New,
                    domain = null,
                ),
            )
        )
    }
}
