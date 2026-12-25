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
package com.wire.android.navigation.runtime

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import com.wire.android.di.metro.WireApplicationGraph
import com.wire.kalium.common.error.CoreFailure
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.session.DoesValidSessionExistResult
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class UnlessLoggedOutTest {

    @Suppress("DEPRECATION")
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun givenValidAccount_whenShown_thenContentIsComposed() =
        assertShows("content", DoesValidSessionExistResult.Success(true))

    @Test
    fun givenLoggedOutAccount_whenShown_thenContentIsNeverComposed() =
        assertShows("logged out", DoesValidSessionExistResult.Success(false))

    @Test
    fun givenLookupFails_whenShown_thenContentIsComposed() =
        assertShows("content", DoesValidSessionExistResult.Failure.Generic(CoreFailure.Unknown(null)))

    private fun assertShows(expected: String, session: DoesValidSessionExistResult) {
        val userId = UserId("user", "wire.test")
        val appGraph = mockk<WireApplicationGraph>()
        coEvery { appGraph.coreLogic.getGlobalScope().doesValidSessionExist(userId) } returns session
        val shown = mutableListOf<String>()

        compose.setContent {
            UnlessLoggedOut(userId, appGraph, onLoggedOut = { shown += "logged out" }) { shown += "content" }
        }
        compose.waitForIdle()

        assertEquals(listOf(expected), shown.distinct())
    }
}
