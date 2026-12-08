/*
 * Wire
 * Copyright (C) 2025 Wire Swiss GmbH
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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.viewModelScope
import com.wire.android.feature.meetings.R
import com.wire.android.feature.meetings.mapper.isSelfUserAttending
import com.wire.android.feature.meetings.mapper.toItemSelfRole
import com.wire.android.feature.meetings.model.MeetingItem
import com.wire.android.feature.meetings.ui.mock.MeetingMocksProvider
import com.wire.android.model.SnackBarMessage
import com.wire.android.model.asSnackBarMessage
import com.wire.android.ui.common.ActionsManager
import com.wire.android.ui.common.ActionsViewModel
import com.wire.android.ui.common.visbility.VisibilityState
import com.wire.android.util.CurrentTimeProvider
import com.wire.android.util.ui.UIText
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.id.MeetingId
import com.wire.kalium.logic.data.meeting.MeetingOccurrence
import com.wire.kalium.logic.feature.call.usecase.ObserveActiveCallsUseCase
import com.wire.kalium.logic.feature.meeting.DeleteMeetingForEveryoneUseCase
import com.wire.kalium.logic.feature.meeting.DeleteMeetingForMeUseCase
import com.wire.kalium.logic.feature.meeting.ObserveMeetingOccurrenceUseCase
import com.wire.kalium.logic.feature.user.ObserveIsMeetingsEnabledUseCase
import dev.zacsweers.metro.Named
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

interface MeetingOptionsMenuViewModel : ActionsManager<MeetingOptionsMenuViewAction> {
    val deleteMeetingDialogState: VisibilityState<DeleteMeetingDialogState> get() = VisibilityState()
    fun observeMeetingStateFlow(occurrenceId: String): StateFlow<MeetingOptionsMenuState>
    fun deleteMeetingForEveryone(meetingId: MeetingId, meetingTitle: String)
    fun deleteMeetingForMe(meetingId: MeetingId, meetingTitle: String)
    fun checkCallStatusAndSendCallAction(conversationId: ConversationId, meetingId: MeetingId)
}

class MeetingOptionsMenuViewModelPreview(currentTimeProvider: CurrentTimeProvider) : MeetingOptionsMenuViewModel {
    private val meetingMocksProvider = MeetingMocksProvider(currentTimeProvider)
    override fun observeMeetingStateFlow(occurrenceId: String): StateFlow<MeetingOptionsMenuState> = MutableStateFlow(
        meetingMocksProvider.getItem(occurrenceId)?.let {
            MeetingOptionsMenuState.Meeting(
                meetingId = it.meetingId,
                conversationId = it.conversationId,
                title = it.title,
                selfRole = it.selfRole,
                isRecurring = it.repeatingInterval != null,
            )
        } ?: MeetingOptionsMenuState.NotAvailable
    )

    override fun deleteMeetingForEveryone(meetingId: MeetingId, meetingTitle: String) = Unit
    override fun deleteMeetingForMe(meetingId: MeetingId, meetingTitle: String) = Unit
    override fun checkCallStatusAndSendCallAction(conversationId: ConversationId, meetingId: MeetingId) = Unit
}

class MeetingOptionsMenuViewModelImpl @Inject constructor(
    private val currentTimeProvider: CurrentTimeProvider,
    private val observeMeetingOccurrenceUseCase: ObserveMeetingOccurrenceUseCase,
    private val deleteMeetingForEveryoneUseCase: DeleteMeetingForEveryoneUseCase,
    private val deleteMeetingForMeUseCase: DeleteMeetingForMeUseCase,
    private val observeActiveCallsUseCase: ObserveActiveCallsUseCase,
    private val observeIsMeetingsEnabledUseCase: ObserveIsMeetingsEnabledUseCase,
    @Named("meetingsGuestsLinksEnabled") private val meetingsGuestsLinksEnabled: Boolean,
) : MeetingOptionsMenuViewModel, ActionsViewModel<MeetingOptionsMenuViewAction>() {
    private val stateFlow: ConcurrentHashMap<String, StateFlow<MeetingOptionsMenuState>> = ConcurrentHashMap()
    override val deleteMeetingDialogState: VisibilityState<DeleteMeetingDialogState> by mutableStateOf(VisibilityState())

    override fun observeMeetingStateFlow(occurrenceId: String): StateFlow<MeetingOptionsMenuState> = stateFlow.getOrPut(occurrenceId) {
        flowOf(occurrenceId)
            .flatMapConcat { occurrenceId ->
                combine(
                    observeMeetingOccurrenceUseCase.invoke(occurrenceId),
                    observeIsMeetingsEnabledUseCase.observeGuestLinkSharingEnabled(),
                    observeIsMeetingsEnabledUseCase(),
                ) { occurrence, guestLinkSharingEnabled, meetingsEnabled ->
                    occurrence?.let {
                        val hasEnded = it.occurrenceEndTime < currentTimeProvider()
                        MeetingOptionsMenuState.Meeting(
                            meetingId = it.meeting.meetingId,
                            conversationId = it.meeting.conversationId,
                            title = it.meeting.title,
                            selfRole = it.selfRole.toItemSelfRole(),
                            meetingLinkEnabled = it.selfRole == MeetingOccurrence.SelfRole.Creator &&
                                meetingsGuestsLinksEnabled && guestLinkSharingEnabled && !hasEnded,
                            editMeetingEnabled = meetingsEnabled && it.selfRole == MeetingOccurrence.SelfRole.Creator && !hasEnded,
                            deleteOption = when (it.selfRole) {
                                MeetingOccurrence.SelfRole.Creator -> MeetingOptionsMenuState.Meeting.DeleteOption.ForEveryone
                                MeetingOccurrence.SelfRole.Member -> MeetingOptionsMenuState.Meeting.DeleteOption.ForMe
                            },
                            isRecurring = it.meeting.recurrence != null,
                        )
                    } ?: MeetingOptionsMenuState.NotAvailable
                }
            }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 500L),
                initialValue = MeetingOptionsMenuState.Loading,
            )
    }

    override fun deleteMeetingForEveryone(meetingId: MeetingId, meetingTitle: String) {
        performDelete(meetingTitle) {
            when (deleteMeetingForEveryoneUseCase(meetingId)) {
                DeleteMeetingForEveryoneUseCase.Result.Success -> null
                is DeleteMeetingForEveryoneUseCase.Result.Failure.CleanupFailed -> DeleteMeetingError.CleanupFailed
                DeleteMeetingForEveryoneUseCase.Result.Failure.NotAllowed -> DeleteMeetingError.NotAllowed
                is DeleteMeetingForEveryoneUseCase.Result.Failure.Other -> DeleteMeetingError.DeleteFailed
            }
        }
    }

    override fun deleteMeetingForMe(meetingId: MeetingId, meetingTitle: String) {
        performDelete(meetingTitle) {
            when (deleteMeetingForMeUseCase(meetingId)) {
                DeleteMeetingForMeUseCase.Result.Success -> null
                is DeleteMeetingForMeUseCase.Result.Failure.CleanupFailed -> DeleteMeetingError.CleanupFailed
                is DeleteMeetingForMeUseCase.Result.Failure.Other -> DeleteMeetingError.LeaveFailed
            }
        }
    }

    private fun performDelete(meetingTitle: String, delete: suspend () -> DeleteMeetingError?) {
        val dialogState = deleteMeetingDialogState.savedState
        if (dialogState?.loading == true || dialogState?.error?.retryable == false) return
        deleteMeetingDialogState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val error = delete()
            if (error == null) {
                deleteMeetingDialogState.update { it.copy(loading = false) }
                deleteMeetingDialogState.dismiss()
                sendAction(
                    MeetingOptionsMenuViewAction.Message(
                        UIText.StringResource(R.string.meeting_deleted_success, meetingTitle).asSnackBarMessage()
                    )
                )
            } else {
                deleteMeetingDialogState.update { it.copy(loading = false, error = error) }
            }
        }
    }

    override fun checkCallStatusAndSendCallAction(conversationId: ConversationId, meetingId: MeetingId) {
        viewModelScope.launch {
            val call = observeActiveCallsUseCase().firstOrNull()?.firstOrNull { it.conversationId == conversationId }
            val action = when {
                call != null && call.status.isSelfUserAttending() -> MeetingOptionsMenuViewAction.ReturnToCall(conversationId, meetingId)
                call != null -> MeetingOptionsMenuViewAction.JoinCall(conversationId, meetingId)
                else -> MeetingOptionsMenuViewAction.StartCall(conversationId, meetingId)
            }
            sendAction(action)
        }
    }
}

sealed interface MeetingOptionsMenuState {
    data object Loading : MeetingOptionsMenuState
    data object NotAvailable : MeetingOptionsMenuState
    data class Meeting(
        val meetingId: MeetingId,
        val conversationId: ConversationId,
        val title: String,
        val isRecurring: Boolean,
        val selfRole: MeetingItem.SelfRole = MeetingItem.SelfRole.Member,
        val deleteOption: DeleteOption = DeleteOption.None,
        val createConversationEnabled: Boolean = false,
        val meetingLinkEnabled: Boolean = false,
        val editMeetingEnabled: Boolean = false,
    ) : MeetingOptionsMenuState {
        enum class DeleteOption {
            ForMe, ForEveryone, None
        }
    }
}

sealed interface MeetingOptionsMenuViewAction {
    data class Message(val message: SnackBarMessage) : MeetingOptionsMenuViewAction
    data class StartCall(val conversationId: ConversationId, val meetingId: MeetingId) : MeetingOptionsMenuViewAction
    data class JoinCall(val conversationId: ConversationId, val meetingId: MeetingId) : MeetingOptionsMenuViewAction
    data class ReturnToCall(val conversationId: ConversationId, val meetingId: MeetingId) : MeetingOptionsMenuViewAction
}
