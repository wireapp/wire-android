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
import com.wire.android.feature.analytics.model.AnalyticsEvent
import com.wire.android.feature.analytics.model.AnalyticsProfileProperties
import com.wire.android.feature.analytics.model.AnalyticsResult
import com.wire.android.feature.analytics.model.AnalyticsSettings
import com.wire.kalium.logic.data.analytics.AnalyticsIdentifierResult
import com.wire.kalium.logic.data.user.UserId
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AnonymousAnalyticsManagerTest {
    @Test
    fun givenTwoEnabledAccounts_whenCallsEndInBackground_thenEachEventUsesItsOwnRecorder() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            firstAccount.results.value = existing("tracking-a")
            secondAccount.results.value = existing("tracking-b")
            runCurrent()

            firstAccount.events.emit(firstEvent)
            secondAccount.events.emit(secondEvent)
            runCurrent()

            verify(exactly = 1) { firstAccount.recorder.sendEvent(firstEvent) }
            verify(exactly = 1) { secondAccount.recorder.sendEvent(secondEvent) }
            verify(exactly = 0) {
                firstAccount.recorder.sendEvent(secondEvent)
                secondAccount.recorder.sendEvent(firstEvent)
                firstAccount.recorder.beginSession()
                secondAccount.recorder.beginSession()
            }
        }
    }

    @Test
    fun givenTwoEnabledAccounts_whenSwitchingForegroundAccount_thenOnlyForegroundTrackingMoves() = runTest {
        val arrangement = Arrangement(backgroundScope, trackViews = true)
        with(arrangement) {
            firstAccount.results.value = existing("tracking-a")
            secondAccount.results.value = existing("tracking-b")
            visible.value = true
            runCurrent()
            manager.sendEvent(firstEvent)
            manager.recordView("Conversation")
            runCurrent()

            activeAccount.value = secondUser
            runCurrent()
            manager.sendEvent(secondEvent)
            manager.stopView("Conversation")
            runCurrent()

            verify(exactly = 1) { firstAccount.recorder.beginSession() }
            verify(exactly = 1) { firstAccount.recorder.endSession() }
            verify(exactly = 1) { secondAccount.recorder.beginSession() }
            verify(exactly = 1) { firstAccount.recorder.sendEvent(firstEvent) }
            verify(exactly = 1) { secondAccount.recorder.sendEvent(secondEvent) }
            verify(exactly = 1) { firstAccount.recorder.recordView("Conversation") }
            verify(exactly = 1) { secondAccount.recorder.stopView("Conversation") }
            verify(exactly = 1) { firstAccount.recorder.setTrackingIdentifier("tracking-a", false) }
            verify(exactly = 1) { secondAccount.recorder.setTrackingIdentifier("tracking-b", false) }
        }
    }

    @Test
    fun givenTwoEnabledAccounts_whenOneOptsOutAndLeaves_thenOtherAccountKeepsRecording() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            firstAccount.results.value = existing("tracking-a")
            secondAccount.results.value = existing("tracking-b")
            runCurrent()
            firstAccount.results.value = result(AnalyticsIdentifierResult.Disabled)
            runCurrent()
            manager.sendEvent(firstUser, firstEvent)
            manager.sendEvent(secondUser, secondEvent)
            runCurrent()
            accounts.value = setOf(secondUser)
            runCurrent()
            manager.sendEvent(firstUser, firstEvent)
            runCurrent()

            verify(exactly = 1) { firstAccount.recorder.halt() }
            verify(exactly = 1) { firstAccount.recorder.stop() }
            verify(exactly = 0) { firstAccount.recorder.sendEvent(any()) }
            verify(exactly = 1) { secondAccount.recorder.sendEvent(secondEvent) }
            verify(exactly = 0) {
                secondAccount.recorder.halt()
                secondAccount.recorder.stop()
            }
        }
    }

    @Test
    fun givenAnAccountIsLoading_whenAnEventArrives_thenItWaitsForThatAccountsSettings() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            manager.sendEvent(secondUser, secondEvent)
            firstAccount.results.value = existing("tracking-a")
            runCurrent()
            verify(exactly = 0) { secondAccount.recorder.sendEvent(any()) }

            secondAccount.results.value = existing("tracking-b")
            runCurrent()
            verify(exactly = 1) { secondAccount.recorder.sendEvent(secondEvent) }
            verify(exactly = 0) { firstAccount.recorder.sendEvent(any()) }
        }
    }

    @Test
    fun givenAnAccountIsInitiallyDisabled_whenItLaterOptsIn_thenOnlyNewEventsAreRecorded() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            manager.sendEvent(firstUser, firstEvent)
            runCurrent()
            firstAccount.results.value = result(AnalyticsIdentifierResult.Disabled)
            runCurrent()
            firstAccount.results.value = existing("tracking-a")
            runCurrent()
            manager.sendEvent(firstUser, secondEvent)
            runCurrent()

            verify(exactly = 0) { firstAccount.recorder.sendEvent(firstEvent) }
            verify(exactly = 1) { firstAccount.recorder.sendEvent(secondEvent) }
        }
    }

    @Test
    fun givenRegistrationAndAnEnabledAccount_whenEventsArrive_thenTheyUseSeparateIdentities() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            registration.results.value = result(AnalyticsIdentifierResult.RegistrationIdentifier("registration"))
            firstAccount.results.value = existing("tracking-a")
            runCurrent()
            manager.sendRegistrationEvent(firstEvent)
            manager.sendEvent(firstUser, secondEvent)
            runCurrent()

            verify(exactly = 1) { registration.recorder.sendEvent(firstEvent) }
            verify(exactly = 1) { firstAccount.recorder.sendEvent(secondEvent) }
            verify(exactly = 0) {
                registration.recorder.sendEvent(secondEvent)
                firstAccount.recorder.sendEvent(firstEvent)
            }
        }
    }

    @Test
    fun givenRegistrationTrackingIsEnabled_whenRegistrationCompletes_thenSendBeforeStopping() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            registration.results.value = result(AnalyticsIdentifierResult.RegistrationIdentifier("registration"))
            activeAccount.value = null
            visible.value = true
            runCurrent()

            manager.sendRegistrationEvent(firstEvent)
            manager.completeRegistration()
            manager.sendRegistrationEvent(secondEvent)

            verifyOrder {
                registration.recorder.sendEvent(firstEvent)
                registration.recorder.sendEvent(AnalyticsEvent.RegistrationPersonalAccount.CreationCompleted)
                registration.recorder.endSession()
                registration.recorder.attemptToSendStoredRequests()
                registration.recorder.stop()
            }
            verify(exactly = 0) {
                registration.recorder.halt()
                registration.recorder.sendEvent(secondEvent)
                firstAccount.recorder.attemptToSendStoredRequests()
            }
        }
    }

    @Test
    fun givenRegistrationTrackingIsDisabled_whenRegistrationCompletes_thenNoSendIsAttempted() = runTest {
        val arrangement = Arrangement(backgroundScope)
        with(arrangement) {
            registration.results.value = result(AnalyticsIdentifierResult.Disabled)
            runCurrent()

            manager.completeRegistration()

            verify(exactly = 0) {
                registration.recorder.sendEvent(any())
                registration.recorder.attemptToSendStoredRequests()
                registration.recorder.stop()
            }
        }
    }

    @Test
    fun givenPropagationIsWaitingForSync_whenEventsArrive_thenBothAccountsCanRecord() = runTest {
        val arrangement = Arrangement(backgroundScope, propagate = { awaitCancellation() })
        with(arrangement) {
            firstAccount.results.value = result(AnalyticsIdentifierResult.NonExistingIdentifier("tracking-a"))
            secondAccount.results.value = existing("tracking-b")
            runCurrent()
            manager.sendEvent(firstUser, firstEvent)
            manager.sendEvent(secondUser, secondEvent)
            runCurrent()

            verify(exactly = 1) { firstAccount.recorder.sendEvent(firstEvent) }
            verify(exactly = 1) { secondAccount.recorder.sendEvent(secondEvent) }
        }
    }

    private class Arrangement(
        scope: CoroutineScope,
        trackViews: Boolean = false,
        propagate: suspend () -> Unit = {},
    ) {
        val firstUser = UserId("first", "wire.com")
        val secondUser = UserId("second", "wire.com")
        val firstEvent = AnalyticsEvent.AppOpen(isTeamMember = false)
        val secondEvent = AnalyticsEvent.AppOpen(isTeamMember = true)
        val accounts = MutableStateFlow(setOf(firstUser, secondUser))
        val activeAccount = MutableStateFlow<UserId?>(firstUser)
        val visible = MutableStateFlow(false)
        val firstAccount = Recording()
        val secondAccount = Recording()
        val registration = Recording()
        private val recordings = mapOf(firstUser to firstAccount, secondUser to secondAccount, null to registration)

        val manager = SessionAnalyticsManager(scope, trackViews).apply {
            init(
                context = mockk<Context>(),
                analyticsSettings = AnalyticsSettings("key", "https://countly.example", false),
                validAccounts = accounts,
                activeAccount = activeAccount,
                appVisible = visible,
                sessionFactory = { user -> recordings.getValue(user).session },
                migrationHandler = {},
                propagationHandler = { _, _ -> propagate() },
            )
        }
    }

    private class Recording {
        val recorder = mockk<AnonymousAnalyticsRecorder>(relaxUnitFun = true) {
            every { setTrackingIdentifier(any(), any()) } returns TrackingIdentifierUpdate.Applied
        }
        val results = MutableStateFlow<AnalyticsResult<Unit>?>(null)
        val events = MutableSharedFlow<AnalyticsEvent>(extraBufferCapacity = 1)
        val session = AnalyticsSession(recorder, results.filterNotNull(), events)
    }

    private fun existing(identifier: String) = result(AnalyticsIdentifierResult.ExistingIdentifier(identifier))

    private fun result(identifier: AnalyticsIdentifierResult) = AnalyticsResult(
        identifierResult = identifier,
        profileProperties = { AnalyticsProfileProperties(false, null, null, null, null) },
        manager = Unit,
    )
}
