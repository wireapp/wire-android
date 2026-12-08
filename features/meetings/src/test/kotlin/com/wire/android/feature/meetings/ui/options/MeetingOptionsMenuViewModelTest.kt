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
package com.wire.android.feature.meetings.ui.options

import app.cash.turbine.test
import com.wire.android.feature.meetings.R
import com.wire.android.model.asSnackBarMessage
import com.wire.android.util.CurrentTimeProvider
import com.wire.android.util.ui.UIText
import com.wire.kalium.common.error.NetworkFailure
import com.wire.kalium.logic.data.call.Call
import com.wire.kalium.logic.data.call.CallStatus
import com.wire.kalium.logic.data.conversation.Conversation
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.id.MeetingId
import com.wire.kalium.logic.data.id.QualifiedID
import com.wire.kalium.logic.data.meeting.Meeting
import com.wire.kalium.logic.data.meeting.MeetingOccurrence
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.call.usecase.ObserveActiveCallsUseCase
import com.wire.kalium.logic.feature.meeting.DeleteMeetingForEveryoneUseCase
import com.wire.kalium.logic.feature.meeting.DeleteMeetingForMeUseCase
import com.wire.kalium.logic.feature.meeting.ObserveMeetingOccurrenceUseCase
import com.wire.kalium.logic.feature.user.ObserveIsMeetingsEnabledUseCase
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.time.Instant
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class MeetingOptionsMenuViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun givenCreatorAndGuestLinksDisabled_whenObserving_thenShareWithGuestsIsNotAvailable() = runTest(dispatcher) {
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Creator, CURRENT_TIME + 1.hours))
            .withMeetingsGuestsLinksEnabled(false)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()
            assertFalse(assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).meetingLinkEnabled)
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenCreatorAndApiDoesNotSupportGuestLinks_whenObserving_thenShareWithGuestsIsNotAvailable() = runTest(dispatcher) {
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Creator, CURRENT_TIME + 1.hours))
            .withGuestLinkSharingEnabled(false)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()
            assertFalse(assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).meetingLinkEnabled)
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenMeetingsDisabled_whenCreatorObservesFutureMeeting_thenEditingIsUnavailable() = runTest(dispatcher) {
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Creator, CURRENT_TIME + 1.hours))
            .apply {
                coEvery { observeIsMeetingsEnabledUseCase() } returns flowOf(false)
                coEvery { observeIsMeetingsEnabledUseCase.observeGuestLinkSharingEnabled() } returns flowOf(false)
            }
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()
            val state = assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem())
            assertFalse(state.editMeetingEnabled)
            assertFalse(state.meetingLinkEnabled)
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenFutureMeeting_andSelfUserIsCreator_whenObserving_thenEditAndDeleteForEveryoneIsAvailable() = runTest(dispatcher) {
        val meeting = meeting(
            selfRole = MeetingOccurrence.SelfRole.Creator,
            occurrenceStartTime = CURRENT_TIME + 1.hours,
            occurrenceEndTime = CURRENT_TIME + 2.hours,
        )
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()

            assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).also {
                assertEquals(MeetingOptionsMenuState.Meeting.DeleteOption.ForEveryone, it.deleteOption)
                assertEquals(true, it.meetingLinkEnabled)
                assertEquals(true, it.editMeetingEnabled)
            }
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenFutureMeeting_andSelfUserIsMember_whenObserving_thenDeleteForMeIsAvailable() = runTest(dispatcher) {
        val meeting = meeting(
            selfRole = MeetingOccurrence.SelfRole.Member,
            occurrenceStartTime = CURRENT_TIME + 1.hours,
            occurrenceEndTime = CURRENT_TIME + 2.hours
        )
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()

            assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).also {
                assertEquals(MeetingOptionsMenuState.Meeting.DeleteOption.ForMe, it.deleteOption)
                assertEquals(false, it.meetingLinkEnabled)
                assertEquals(false, it.editMeetingEnabled)
            }
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenPastMeeting_andSelfUserIsCreator_whenObserving_thenMeetingLinkAndEditAreNotAvailable() = runTest(dispatcher) {
        val meeting = meeting(
            selfRole = MeetingOccurrence.SelfRole.Creator,
            occurrenceStartTime = CURRENT_TIME - 2.hours,
            occurrenceEndTime = CURRENT_TIME - 1.hours,
        )
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()

            assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).also {
                assertEquals(MeetingOptionsMenuState.Meeting.DeleteOption.ForEveryone, it.deleteOption)
                assertEquals(false, it.meetingLinkEnabled)
                assertEquals(false, it.editMeetingEnabled)
            }
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenPastMeeting_andSelfUserIsMember_whenObserving_thenEditIsNotAvailableAndDeleteForMeIsAvailable() = runTest(dispatcher) {
        val meeting = meeting(
            selfRole = MeetingOccurrence.SelfRole.Member,
            occurrenceStartTime = CURRENT_TIME - 2.hours,
            occurrenceEndTime = CURRENT_TIME - 1.hours,
        )
        val (_, viewModel) = Arrangement()
            .withObservedMeeting(meeting)
            .arrange()

        viewModel.observeMeetingStateFlow(OCCURRENCE_ID).test {
            assertEquals(MeetingOptionsMenuState.Loading, awaitItem())
            runCurrent()

            assertInstanceOf<MeetingOptionsMenuState.Meeting>(awaitItem()).also {
                assertEquals(MeetingOptionsMenuState.Meeting.DeleteOption.ForMe, it.deleteOption)
                assertEquals(false, it.meetingLinkEnabled)
                assertEquals(false, it.editMeetingEnabled)
            }
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenSuccess_whenDeletingMeetingForEveryone_thenSuccessMessageIsSentAndDialogIsDismissed() = runTest(dispatcher) {
        val (arrangement, viewModel) = Arrangement()
            .withDeleteMeetingForEveryoneResult(DeleteMeetingForEveryoneUseCase.Result.Success)
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForEveryoneDialogState())

        viewModel.actions.test {
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()

            coVerify(exactly = 1) { arrangement.deleteMeetingForEveryoneUseCase.invoke(MEETING_ID) }
            assertFalse(viewModel.deleteMeetingDialogState.isVisible)
            assertEquals(
                MeetingOptionsMenuViewAction.Message(
                    UIText.StringResource(R.string.meeting_deleted_success, MEETING_TITLE).asSnackBarMessage()
                ),
                awaitItem()
            )
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenFailure_whenDeletingMeetingForEveryone_thenDialogAllowsRetryWithoutFailureMessage() = runTest(dispatcher) {
        val (arrangement, viewModel) = Arrangement()
            .withDeleteMeetingForEveryoneResult(
                DeleteMeetingForEveryoneUseCase.Result.Failure.Other(NetworkFailure.NoNetworkConnection(null))
            )
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForEveryoneDialogState())

        viewModel.actions.test {
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            assertEquals(true, viewModel.deleteMeetingDialogState.savedState?.loading)
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()

            coVerify(exactly = 1) { arrangement.deleteMeetingForEveryoneUseCase(MEETING_ID) }
            assertEquals(true, viewModel.deleteMeetingDialogState.isVisible)
            assertEquals(DeleteMeetingError.DeleteFailed, viewModel.deleteMeetingDialogState.savedState?.error)
            assertEquals(false, viewModel.deleteMeetingDialogState.savedState?.loading)
            expectNoEvents()

            arrangement.withDeleteMeetingForEveryoneResult(DeleteMeetingForEveryoneUseCase.Result.Success)
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()
            assertFalse(viewModel.deleteMeetingDialogState.isVisible)
            coVerify(exactly = 2) { arrangement.deleteMeetingForEveryoneUseCase(MEETING_ID) }
            awaitItem()
        }
    }

    @Test
    fun givenSuccess_whenDeletingMeetingForMe_thenSuccessMessageIsSentAndDialogIsDismissed() = runTest(dispatcher) {
        val (arrangement, viewModel) = Arrangement()
            .withDeleteMeetingForMeResult(DeleteMeetingForMeUseCase.Result.Success)
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForMeDialogState())

        viewModel.actions.test {
            viewModel.deleteMeetingForMe(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()

            coVerify(exactly = 1) { arrangement.deleteMeetingForMeUseCase.invoke(MEETING_ID) }
            assertFalse(viewModel.deleteMeetingDialogState.isVisible)
            assertEquals(
                MeetingOptionsMenuViewAction.Message(
                    UIText.StringResource(R.string.meeting_deleted_success, MEETING_TITLE).asSnackBarMessage()
                ),
                awaitItem()
            )
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenFailure_whenDeletingMeetingForMe_thenDialogAllowsRetryWithoutFailureMessage() = runTest(dispatcher) {
        val (arrangement, viewModel) = Arrangement()
            .withDeleteMeetingForMeResult(
                DeleteMeetingForMeUseCase.Result.Failure.Other(NetworkFailure.NoNetworkConnection(null))
            )
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForMeDialogState())

        viewModel.actions.test {
            viewModel.deleteMeetingForMe(MEETING_ID, MEETING_TITLE)
            assertEquals(true, viewModel.deleteMeetingDialogState.savedState?.loading)
            viewModel.deleteMeetingForMe(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()

            coVerify(exactly = 1) { arrangement.deleteMeetingForMeUseCase(MEETING_ID) }
            assertEquals(true, viewModel.deleteMeetingDialogState.isVisible)
            assertEquals(DeleteMeetingError.LeaveFailed, viewModel.deleteMeetingDialogState.savedState?.error)
            assertEquals(false, viewModel.deleteMeetingDialogState.savedState?.loading)
            expectNoEvents()

            arrangement.withDeleteMeetingForMeResult(DeleteMeetingForMeUseCase.Result.Success)
            viewModel.deleteMeetingForMe(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()
            assertFalse(viewModel.deleteMeetingDialogState.isVisible)
            coVerify(exactly = 2) { arrangement.deleteMeetingForMeUseCase(MEETING_ID) }
            awaitItem()
        }
    }

    @Test
    fun givenRemoteDeletionWithCleanupFailure_whenDeleting_thenShowsAcknowledgementWarningWithoutFailureMessage() = runTest(dispatcher) {
        val (arrangement, viewModel) = Arrangement()
            .withDeleteMeetingForEveryoneResult(
                DeleteMeetingForEveryoneUseCase.Result.Failure.CleanupFailed(NetworkFailure.NoNetworkConnection(null))
            )
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForEveryoneDialogState())
        viewModel.actions.test {
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()
            assertEquals(DeleteMeetingError.CleanupFailed, viewModel.deleteMeetingDialogState.savedState?.error)
            assertEquals(false, viewModel.deleteMeetingDialogState.savedState?.error?.retryable)
            assertEquals(true, viewModel.deleteMeetingDialogState.isVisible)
            assertEquals(false, viewModel.deleteMeetingDialogState.savedState?.loading)
            expectNoEvents()
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()
            viewModel.deleteMeetingDialogState.dismiss()
            assertFalse(viewModel.deleteMeetingDialogState.isVisible)
            coVerify(exactly = 1) { arrangement.deleteMeetingForEveryoneUseCase(MEETING_ID) }
        }
    }

    @Test
    fun givenDeleteNotAllowed_whenDeleting_thenShowsNonRetryableModal() = runTest(dispatcher) {
        val (_, viewModel) = Arrangement()
            .withDeleteMeetingForEveryoneResult(DeleteMeetingForEveryoneUseCase.Result.Failure.NotAllowed)
            .arrange()
        viewModel.deleteMeetingDialogState.show(deleteMeetingForEveryoneDialogState())
        viewModel.actions.test {
            viewModel.deleteMeetingForEveryone(MEETING_ID, MEETING_TITLE)
            advanceUntilIdle()
            assertEquals(DeleteMeetingError.NotAllowed, viewModel.deleteMeetingDialogState.savedState?.error)
            assertEquals(false, viewModel.deleteMeetingDialogState.savedState?.error?.retryable)
            expectNoEvents()
        }
    }

    @Test
    fun givenEstablishedCall_whenCheckingCallStatus_thenSendReturnToCallAction() = runTest(dispatcher) {
        val call = call(CallStatus.ESTABLISHED)
        val (arrangement, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Member, CURRENT_TIME + 1.hours))
            .arrange()
        coEvery { arrangement.observeActiveCallsUseCase.invoke() } returns flowOf(listOf(call))

        viewModel.actions.test {
            viewModel.checkCallStatusAndSendCallAction(call.conversationId, MEETING_ID)
            advanceUntilIdle()

            assertEquals(MeetingOptionsMenuViewAction.ReturnToCall(call.conversationId, MEETING_ID), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenStillOngoingCall_whenCheckingCallStatus_thenSendJoinCallAction() = runTest(dispatcher) {
        val call = call(CallStatus.STILL_ONGOING)
        val (arrangement, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Member, CURRENT_TIME + 1.hours))
            .arrange()
        coEvery { arrangement.observeActiveCallsUseCase.invoke() } returns flowOf(listOf(call))

        viewModel.actions.test {
            viewModel.checkCallStatusAndSendCallAction(call.conversationId, MEETING_ID)
            advanceUntilIdle()

            assertEquals(MeetingOptionsMenuViewAction.JoinCall(call.conversationId, MEETING_ID), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenNoActiveCall_whenCheckingCallStatus_thenSendStartCallAction() = runTest(dispatcher) {
        val call = call(CallStatus.ESTABLISHED)
        val (arrangement, viewModel) = Arrangement()
            .withObservedMeeting(meeting(MeetingOccurrence.SelfRole.Member, CURRENT_TIME + 1.hours))
            .arrange()
        coEvery { arrangement.observeActiveCallsUseCase.invoke() } returns flowOf(emptyList())

        viewModel.actions.test {
            viewModel.checkCallStatusAndSendCallAction(call.conversationId, MEETING_ID)
            advanceUntilIdle()

            assertEquals(MeetingOptionsMenuViewAction.StartCall(call.conversationId, MEETING_ID), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    private fun meeting(
        selfRole: MeetingOccurrence.SelfRole,
        occurrenceStartTime: Instant,
        occurrenceEndTime: Instant = occurrenceStartTime + 30.minutes
    ) = MeetingOccurrence(
        participants = emptyList(),
        meeting = Meeting(
            meetingId = MEETING_ID,
            conversationId = CONVERSATION_ID,
            creatorId = UserId("creator-id", "domain"),
            title = MEETING_TITLE,
            startTime = occurrenceStartTime,
            endTime = occurrenceEndTime,
            tzid = "Europe/Berlin",
            recurrence = null,
        ),
        occurrenceId = OCCURRENCE_ID,
        conversationName = "Meeting conversation",
        conversationType = MeetingOccurrence.ConversationType.Group,
        occurrenceStartTime = occurrenceStartTime,
        occurrenceEndTime = occurrenceEndTime,
        selfRole = selfRole,
    )

    private fun call(status: CallStatus) = Call(
        conversationId = CONVERSATION_ID,
        status = status,
        isMuted = false,
        isCameraOn = true,
        isCbrEnabled = false,
        callerId = QualifiedID("some_id", "some_domain"),
        conversationName = "some_name",
        conversationType = Conversation.Type.Group.Regular,
        callerName = "some_name",
        callerTeamName = "some_team_name"
    )

    private fun deleteMeetingForEveryoneDialogState() = DeleteMeetingDialogState(
        deleteType = DeleteMeetingType.ForEveryone,
        meetingId = MEETING_ID,
        meetingTitle = MEETING_TITLE,
        isRecurring = false,
    )

    private fun deleteMeetingForMeDialogState() = DeleteMeetingDialogState(
        deleteType = DeleteMeetingType.ForMe,
        meetingId = MEETING_ID,
        meetingTitle = MEETING_TITLE,
        isRecurring = false,
    )

    private class Arrangement {
        private var meetingsGuestsLinksEnabled: Boolean = true

        fun withMeetingsGuestsLinksEnabled(enabled: Boolean) = apply {
            meetingsGuestsLinksEnabled = enabled
        }

        @MockK
        lateinit var observeMeetingOccurrenceUseCase: ObserveMeetingOccurrenceUseCase

        @MockK
        lateinit var deleteMeetingForEveryoneUseCase: DeleteMeetingForEveryoneUseCase

        @MockK
        lateinit var deleteMeetingForMeUseCase: DeleteMeetingForMeUseCase

        @MockK
        lateinit var observeActiveCallsUseCase: ObserveActiveCallsUseCase

        @MockK
        lateinit var observeIsMeetingsEnabledUseCase: ObserveIsMeetingsEnabledUseCase

        val currentTimeProvider = CurrentTimeProvider { CURRENT_TIME }

        init {
            MockKAnnotations.init(this)
            coEvery { observeMeetingOccurrenceUseCase.invoke(OCCURRENCE_ID) } returns flowOf(null)
            coEvery { observeIsMeetingsEnabledUseCase.observeGuestLinkSharingEnabled() } returns flowOf(true)
            coEvery { observeIsMeetingsEnabledUseCase() } returns flowOf(true)
            coEvery { deleteMeetingForEveryoneUseCase.invoke(MEETING_ID) } returns DeleteMeetingForEveryoneUseCase.Result.Success
            coEvery { deleteMeetingForMeUseCase.invoke(MEETING_ID) } returns DeleteMeetingForMeUseCase.Result.Success
        }
        fun withObservedMeeting(meeting: MeetingOccurrence?) = apply {
            coEvery { observeMeetingOccurrenceUseCase.invoke(OCCURRENCE_ID) } returns flowOf(meeting)
        }
        fun withGuestLinkSharingEnabled(enabled: Boolean) = apply {
            coEvery { observeIsMeetingsEnabledUseCase.observeGuestLinkSharingEnabled() } returns flowOf(enabled)
        }
        fun withDeleteMeetingForEveryoneResult(result: DeleteMeetingForEveryoneUseCase.Result) = apply {
            coEvery { deleteMeetingForEveryoneUseCase.invoke(MEETING_ID) } returns result
        }
        fun withDeleteMeetingForMeResult(result: DeleteMeetingForMeUseCase.Result) = apply {
            coEvery { deleteMeetingForMeUseCase.invoke(MEETING_ID) } returns result
        }
        fun arrange() = this to MeetingOptionsMenuViewModelImpl(
            currentTimeProvider = currentTimeProvider,
            observeMeetingOccurrenceUseCase = observeMeetingOccurrenceUseCase,
            deleteMeetingForEveryoneUseCase = deleteMeetingForEveryoneUseCase,
            deleteMeetingForMeUseCase = deleteMeetingForMeUseCase,
            observeActiveCallsUseCase = observeActiveCallsUseCase,
            observeIsMeetingsEnabledUseCase = observeIsMeetingsEnabledUseCase,
            meetingsGuestsLinksEnabled = meetingsGuestsLinksEnabled,
        )
    }

    private companion object {
        const val OCCURRENCE_ID = "occurrence-id"
        const val MEETING_TITLE = "Weekly sync"
        val CURRENT_TIME = Instant.parse("2026-08-01T12:00:00Z")
        val MEETING_ID = MeetingId("meeting-id", "domain")
        val CONVERSATION_ID = ConversationId("conversation-id", "domain")
    }
}
