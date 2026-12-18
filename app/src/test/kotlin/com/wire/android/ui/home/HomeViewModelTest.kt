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
package com.wire.android.ui.home

import app.cash.turbine.test
import com.wire.android.config.CoroutineTestExtension
import com.wire.android.datastore.GlobalDataStore
import com.wire.android.datastore.UserDataStore
import com.wire.android.datastore.UserDataStoreProvider
import com.wire.android.framework.TestUser
import com.wire.android.ui.WireActivityViewModelTest.Companion.TEST_ACCOUNT_INFO
import com.wire.kalium.logic.data.user.SelfUser
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.data.user.UserAvailabilityStatus
import com.wire.kalium.logic.feature.client.NeedsToRegisterClientUseCase
import com.wire.kalium.logic.feature.legalhold.LegalHoldStateForSelfUser
import com.wire.kalium.logic.feature.legalhold.ObserveLegalHoldStateForSelfUserUseCase
import com.wire.kalium.logic.feature.personaltoteamaccount.CanMigrateFromPersonalToTeamUseCase
import com.wire.kalium.logic.feature.user.ObserveSelfUserUseCase
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(CoroutineTestExtension::class)
class HomeViewModelTest {
    @Test
    fun `given legal hold request pending, then shouldDisplayLegalHoldIndicator is true`() =
        runTest {
            // given
            val (_, viewModel) = Arrangement()
                .withLegalHoldStatus(flowOf(LegalHoldStateForSelfUser.PendingRequest))
                .arrange()
            // then
            assertEquals(true, viewModel.homeState.shouldDisplayLegalHoldIndicator)
        }

    @Test
    fun `given legal hold enabled, then shouldDisplayLegalHoldIndicator is true`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withLegalHoldStatus(flowOf(LegalHoldStateForSelfUser.Enabled))
            .arrange()
        // then
        assertEquals(true, viewModel.homeState.shouldDisplayLegalHoldIndicator)
    }

    @Test
    fun `given legal hold disabled and no request available, then shouldDisplayLegalHoldIndicator is false`() =
        runTest {
            // given
            val (_, viewModel) = Arrangement()
                .withLegalHoldStatus(flowOf(LegalHoldStateForSelfUser.Disabled))
                .arrange()
            // then
            assertEquals(false, viewModel.homeState.shouldDisplayLegalHoldIndicator)
        }

    @Test
    fun `given legal hold enabled, when user status changes, then shouldDisplayLegalHoldIndicator should keep the same`() =
        runTest {
            // given
            val selfFlow =
                MutableStateFlow(TestUser.SELF_USER.copy(availabilityStatus = UserAvailabilityStatus.AVAILABLE))
            val (_, viewModel) = Arrangement()
                .withLegalHoldStatus(flowOf(LegalHoldStateForSelfUser.Enabled))
                .withSelfUser(selfFlow)
                .arrange()
            // when
            selfFlow.emit(TestUser.SELF_USER.copy(availabilityStatus = UserAvailabilityStatus.AWAY))
            // then
            assertEquals(true, viewModel.homeState.shouldDisplayLegalHoldIndicator)
        }

    @Test
    fun `given client not registered, when checking requirements, then return HomeRequirement RegisterDevice`() = runTest {
        // given
        val (arrangement, viewModel) = Arrangement()
            .withNeedsToRegisterClientReturning(true)
            .arrange()
        viewModel.actions.test {
            // when
            viewModel.checkRequirements()
            // then
            assertEquals(HomeRequirement.RegisterDevice(TEST_ACCOUNT_INFO.userId), expectMostRecentItem())
        }
    }

    @Test
    fun `given a session graph account, when checking requirements, then use that account without global session lookup`() = runTest {
        val graphAccount = UserId("graph-account", "wire.test")
        val (_, viewModel) = Arrangement(currentAccount = graphAccount)
            .withNeedsToRegisterClientReturning(true)
            .arrange()

        viewModel.actions.test {
            viewModel.checkRequirements()

            assertEquals(HomeRequirement.RegisterDevice(graphAccount), expectMostRecentItem())
        }
    }

    @Test
    fun `given initial sync not completed, when checking requirements, then return HomeRequirement InitialSync`() = runTest {
        // given
        val (arrangement, viewModel) = Arrangement()
            .withNeedsToRegisterClientReturning(false)
            .withInitialSyncCompletedReturning(flowOf(false))
            .arrange()
        viewModel.actions.test {
            // when
            viewModel.checkRequirements()
            // then
            assertEquals(HomeRequirement.InitialSync, expectMostRecentItem())
        }
    }

    @Test
    fun `given handle not set, when checking requirements, then return HomeRequirement CreateAccountUsername`() = runTest {
        // given
        val (arrangement, viewModel) = Arrangement()
            .withNeedsToRegisterClientReturning(false)
            .withInitialSyncCompletedReturning(flowOf(true))
            .withSelfUser(flowOf(TestUser.SELF_USER.copy(handle = null)))
            .arrange()
        viewModel.actions.test {
            // when
            viewModel.checkRequirements()
            // then
            assertEquals(HomeRequirement.CreateAccountUsername, expectMostRecentItem())
        }
    }

    @Test
    fun `given self user is not persisted yet, when observing create team indicator, then wait before checking migration eligibility`() =
        runTest {
            // given
            val selfUserFlow = MutableSharedFlow<SelfUser>()
            val (arrangement, viewModel) = Arrangement()
                .withSelfUser(selfUserFlow)
                .withCanMigrateFromPersonalToTeamReturning(false)
                .arrange()

            // then
            coVerify(exactly = 0) { arrangement.canMigrateFromPersonalToTeam() }

            // when
            selfUserFlow.emit(TestUser.SELF_USER)
            advanceUntilIdle()

            // then
            coVerify(exactly = 1) { arrangement.canMigrateFromPersonalToTeam() }
            assertEquals(false, viewModel.homeState.shouldShowCreateTeamUnreadIndicator)
        }

    internal class Arrangement(
        private val currentAccount: UserId = TEST_ACCOUNT_INFO.userId,
    ) {

        @MockK
        lateinit var dataStore: UserDataStore

        @MockK
        lateinit var userDataStoreProvider: UserDataStoreProvider

        @MockK
        lateinit var observeSelfUser: ObserveSelfUserUseCase

        @MockK
        lateinit var needsToRegisterClient: NeedsToRegisterClientUseCase

        @MockK
        lateinit var observeLegalHoldStatusForSelfUser: ObserveLegalHoldStateForSelfUserUseCase

        @MockK
        lateinit var canMigrateFromPersonalToTeam: CanMigrateFromPersonalToTeamUseCase

        @MockK
        lateinit var globalDataStore: GlobalDataStore

        private val viewModel by lazy {
            HomeViewModel(
                userDataStoreProvider = userDataStoreProvider,
                currentAccount = currentAccount,
                observeSelf = observeSelfUser,
                needsToRegisterClient = needsToRegisterClient,
                observeLegalHoldStatusForSelfUser = observeLegalHoldStatusForSelfUser,
                canMigrateFromPersonalToTeam = canMigrateFromPersonalToTeam,
                globalDataStore = globalDataStore,
            )
        }

        init {
            MockKAnnotations.init(this, relaxUnitFun = true)
            withSelfUser(flowOf(TestUser.SELF_USER))
            withCanMigrateFromPersonalToTeamReturning(true)
            withLegalHoldStatus(flowOf(LegalHoldStateForSelfUser.Disabled))
            every { userDataStoreProvider.getOrCreate(currentAccount) } returns dataStore
            every { globalDataStore.isImageQualityHintSeenFlow() } returns flowOf(true)
        }

        fun withSelfUser(result: Flow<SelfUser>) = apply {
            coEvery { observeSelfUser.invoke() } returns result
        }

        fun withCanMigrateFromPersonalToTeamReturning(result: Boolean) = apply {
            coEvery { canMigrateFromPersonalToTeam.invoke() } returns result
            coEvery { dataStore.isCreateTeamNoticeRead() } returns flowOf(false)
        }

        fun withLegalHoldStatus(result: Flow<LegalHoldStateForSelfUser>) = apply {
            coEvery { observeLegalHoldStatusForSelfUser.invoke() } returns result
        }

        fun withNeedsToRegisterClientReturning(result: Boolean) = apply {
            coEvery { needsToRegisterClient() } returns result
        }

        fun withInitialSyncCompletedReturning(result: Flow<Boolean>) = apply {
            coEvery { dataStore.initialSyncCompleted } returns result
        }

        fun arrange() = this to viewModel
    }
}
