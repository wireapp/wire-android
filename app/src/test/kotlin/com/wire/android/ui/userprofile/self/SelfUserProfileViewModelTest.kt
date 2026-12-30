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
package com.wire.android.ui.userprofile.self

import com.wire.android.config.CoroutineTestExtension
import com.wire.android.framework.TestTeam
import com.wire.android.framework.TestUser
import com.wire.android.ui.legalhold.banner.LegalHoldUIState
import com.wire.kalium.logic.data.team.Team
import com.wire.kalium.logic.data.user.SelfUser
import com.wire.kalium.logic.feature.legalhold.LegalHoldStateForSelfUser
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(CoroutineTestExtension::class)
class SelfUserProfileViewModelTest {

    @Test
    fun `given open personal profile, when membership changes, then hide banner before team details arrive`() = runTest {
        val personal = TestUser.SELF_USER.copy(teamId = null, completePicture = null)
        val membership = MutableStateFlow<Pair<SelfUser, Team?>>(personal to null)
        val (_, viewModel) = SelfUserProfileViewModelArrangement()
            .also { coEvery { it.observeSelfUserWithTeam() } returns membership }
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
            .arrange()
        runCurrent()
        assertTrue(viewModel.userProfileState.isAbleToMigrateToTeamAccount)

        val member = personal.copy(teamId = TestTeam.TEAM_ID)
        membership.value = member to null
        runCurrent()
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
        assertEquals(null, viewModel.userProfileState.teamName)

        membership.value = member to TestTeam.TEAM
        runCurrent()
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
        assertEquals(TestTeam.TEAM.name, viewModel.userProfileState.teamName)
    }

    @Test
    fun `given personal account without team migration support, then keep banner hidden`() = runTest {
        val personal = TestUser.SELF_USER.copy(teamId = null, completePicture = null)
        val (_, viewModel) = SelfUserProfileViewModelArrangement()
            .also {
                coEvery { it.observeSelfUserWithTeam() } returns flowOf(personal to null)
                coEvery { it.canMigrateFromPersonalToTeam() } returns false
            }
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
            .arrange()
        runCurrent()
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
    }

    @Test
    fun `given existing membership without team details, then never show migration banner`() = runTest {
        val (arrangement, viewModel) = SelfUserProfileViewModelArrangement()
            .also {
                coEvery { it.observeSelfUserWithTeam() } returns flowOf(TestUser.SELF_USER to null)
            }
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
            .arrange()
        runCurrent()
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
        coVerify(exactly = 0) { arrangement.canMigrateFromPersonalToTeam() }
    }

    @Test
    fun `given pending team migration eligibility check, when membership changes, then cancel stale result`() = runTest {
        val personal = TestUser.SELF_USER.copy(teamId = null, completePicture = null)
        val membership = MutableStateFlow<Pair<SelfUser, Team?>>(personal to null)
        val pendingEligibility = CompletableDeferred<Boolean>()
        val checkStarted = CompletableDeferred<Unit>()
        var checkCancelled = false
        val (_, viewModel) = SelfUserProfileViewModelArrangement()
            .also {
                coEvery { it.observeSelfUserWithTeam() } returns membership
                coEvery { it.canMigrateFromPersonalToTeam() } coAnswers {
                    checkStarted.complete(Unit)
                    try {
                        pendingEligibility.await()
                    } finally {
                        checkCancelled = true
                    }
                }
            }
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
            .arrange()
        runCurrent()
        assertTrue(checkStarted.isCompleted)

        membership.value = personal.copy(teamId = TestTeam.TEAM_ID) to TestTeam.TEAM
        runCurrent()
        assertTrue(checkCancelled)
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
        assertEquals(TestTeam.TEAM.name, viewModel.userProfileState.teamName)

        pendingEligibility.complete(true)
        runCurrent()
        assertFalse(viewModel.userProfileState.isAbleToMigrateToTeamAccount)
    }

    @Test
    fun `given create team notice is active, when opening profile, then remember it and mark it as read`() = runTest {
        val (arrangement, viewModel) = SelfUserProfileViewModelArrangement()
            .also { arrangement ->
                coEvery { arrangement.getSelfTeamId() } returns null
                coEvery { arrangement.userDataStore.isCreateTeamNoticeRead() } returns flowOf(false)
            }
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
            .arrange()

        assertEquals(true, viewModel.wasMigrationDotActiveWhenProfileOpened())
        coVerify(exactly = 1) {
            arrangement.userDataStore.setIsCreateTeamNoticeRead(true)
        }
    }

    @Test
    fun `given legal hold request pending, then isUnderLegalHold is pending`() = runTest {
        // given
        val (_, viewModel) = SelfUserProfileViewModelArrangement()
            .withLegalHoldStatus(LegalHoldStateForSelfUser.PendingRequest)
            .arrange()
        // then
        assertEquals(LegalHoldUIState.Pending, viewModel.userProfileState.legalHoldStatus)
    }

    @Test
    fun `given legal hold enabled, then isUnderLegalHold is active`() = runTest {
        // given
        val (_, viewModel) = SelfUserProfileViewModelArrangement()
            .withLegalHoldStatus(LegalHoldStateForSelfUser.Enabled)
            .arrange()
        // then
        assertEquals(LegalHoldUIState.Active, viewModel.userProfileState.legalHoldStatus)
    }

    @Test
    fun `given legal hold disabled and no request available, then isUnderLegalHold is none`() =
        runTest {
            // given
            val (_, viewModel) = SelfUserProfileViewModelArrangement()
                .withLegalHoldStatus(LegalHoldStateForSelfUser.Disabled)
                .arrange()
            // then
            assertEquals(LegalHoldUIState.None, viewModel.userProfileState.legalHoldStatus)
        }
}
