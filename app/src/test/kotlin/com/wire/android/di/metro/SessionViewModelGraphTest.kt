/*
 * Wire
 * Copyright (C) 2026 Wire Swiss GmbH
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
package com.wire.android.di.metro

import android.content.Context
import androidx.lifecycle.viewmodel.CreationExtras
import com.wire.android.config.CoroutineTestExtension
import com.wire.android.navigation.runtime.SessionGraphStoreViewModel
import com.wire.android.navigation.runtime.SessionGraphUnavailableException
import com.wire.android.ui.home.settings.account.displayname.ChangeDisplayNameViewModel
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.UserSessionScope
import com.wire.kalium.logic.feature.user.GetSelfUserUseCase
import com.wire.kalium.logic.featureFlags.KaliumConfigs
import dev.zacsweers.metro.createGraphFactory
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(CoroutineTestExtension::class)
class SessionViewModelGraphTest {

    private val getSelf = getSelfUseCase()
    private val getSelfAfterNewLogin = getSelfUseCase()
    private val getOtherSelf = getSelfUseCase()

    private val coreLogic = mockk<CoreLogic>(relaxed = true) {
        every { getSessionScope(USER_ID) } returnsMany listOf(sessionWith(getSelf), sessionWith(getSelfAfterNewLogin))
        every { getSessionScope(OTHER_USER_ID) } returns sessionWith(getOtherSelf)
    }

    private val appGraph = createGraphFactory<WireApplicationGraph.Factory>().create(
        context = mockk<Context>(relaxed = true),
        kaliumConfigs = KaliumConfigs(),
        coreLogic = coreLogic,
        globalScope = mockk(relaxed = true),
        sessions = mockk(relaxed = true),
    )

    @Test
    fun givenSessionGraph_whenCreatingViewModels_thenSessionIsNotOpenedAgain() {
        val graph = appGraph.createSessionViewModelGraph(USER_ID)

        graph.createViewModel()
        graph.createViewModel()

        verify(exactly = 1) { coreLogic.getSessionScope(any()) }
        coVerify(exactly = 2) { getSelf() }
    }

    @Test
    fun givenAccountLoggedInAgain_whenCreatingNewGraph_thenItsViewModelsUseTheNewSession() {
        appGraph.createSessionViewModelGraph(USER_ID)

        appGraph.createSessionViewModelGraph(USER_ID).createViewModel()

        coVerify(exactly = 0) { getSelf() }
        coVerify(exactly = 1) { getSelfAfterNewLogin() }
    }

    @Test
    fun givenTwoAccounts_whenCreatingViewModels_thenEachGraphUsesItsOwnSession() {
        val graph = appGraph.createSessionViewModelGraph(USER_ID)
        val otherGraph = appGraph.createSessionViewModelGraph(OTHER_USER_ID)

        otherGraph.createViewModel()
        coVerify(exactly = 0) { getSelf() }

        graph.createViewModel()
        coVerify(exactly = 1) { getSelf() }
        coVerify(exactly = 1) { getOtherSelf() }
    }

    @Test
    fun givenSessionIsCancelled_whenResolvingItsGraph_thenStoreRefusesIt() {
        val sessionJob = SupervisorJob()
        every { coreLogic.getSessionScope(USER_ID) } returns sessionWith(getSelf, sessionJob)
        val store = SessionGraphStoreViewModel(appGraph)
        store.graphFor(USER_ID)

        sessionJob.cancel()

        assertThrows(SessionGraphUnavailableException::class.java) { store.graphFor(USER_ID) }
    }

    private fun AppSessionViewModelGraph.createViewModel() =
        metroViewModelFactory.create(ChangeDisplayNameViewModel::class, CreationExtras.Empty)

    private fun getSelfUseCase() = mockk<GetSelfUserUseCase> {
        coEvery { this@mockk() } returns null
    }

    private fun sessionWith(getSelfUser: GetSelfUserUseCase, job: Job = SupervisorJob()) = mockk<UserSessionScope>(relaxed = true) {
        every { coroutineContext } returns job
        every { users.getSelfUser } returns getSelfUser
    }

    private companion object {
        val USER_ID = UserId("user", "domain")
        val OTHER_USER_ID = UserId("other", "domain")
    }
}
