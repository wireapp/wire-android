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
package com.wire.android.feature.meetings.ui.create

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.wire.android.di.metro.WireAssistedViewModelBinding
import com.wire.android.feature.meetings.mapper.toRepeatingInterval
import com.wire.android.feature.meetings.model.MeetingItem
import com.wire.android.feature.meetings.ui.NewMeetingResult
import com.wire.android.feature.meetings.ui.MeetingsManualViewModelFactoryGroup
import com.wire.android.feature.meetings.ui.create.NewMeetingState.Companion.initialState
import com.wire.android.feature.meetings.ui.create.NewMeetingViewModel.Companion.GENERATED_PASSWORD_LENGTH
import com.wire.android.feature.meetings.ui.create.NewMeetingViewModel.Companion.MEETING_NAME_MAX_COUNT
import com.wire.android.mapper.ContactMapper
import com.wire.android.model.Contact
import com.wire.android.search.groups.SearchGroup
import com.wire.android.ui.common.ActionsManager
import com.wire.android.ui.common.ActionsViewModel
import com.wire.android.ui.common.textfield.textAsFlow
import com.wire.android.util.CurrentTimeProvider
import com.wire.android.util.time.CurrentTimeZoneProvider
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.id.MeetingId
import com.wire.kalium.logic.data.meeting.Meeting
import com.wire.kalium.logic.data.meeting.CreateMeeting
import com.wire.kalium.logic.data.meeting.UpdateMeeting
import com.wire.kalium.logic.data.user.OtherUser
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.auth.ValidateEmailUseCase
import com.wire.kalium.logic.feature.auth.ValidatePasswordUseCase
import com.wire.kalium.logic.feature.conversation.ObserveConversationMembersUseCase
import com.wire.kalium.logic.feature.conversation.RenameConversationUseCase
import com.wire.kalium.logic.feature.conversation.RenamingResult
import com.wire.kalium.logic.feature.meeting.CreateNewMeetingUseCase
import com.wire.kalium.logic.feature.meeting.GetNextUnfinishedMeetingOccurrenceUseCase
import com.wire.kalium.logic.feature.meeting.MeetingSaveWarning
import com.wire.kalium.logic.feature.meeting.UpdateMeetingUseCase
import com.wire.kalium.logic.feature.user.IsMeetingsEnabledUseCase
import com.wire.kalium.logic.util.RandomPassword
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlin.time.Duration.Companion.hours
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

@Suppress("TooManyFunctions")
interface NewMeetingViewModel : ActionsManager<NewMeetingViewActions> {
    val currentTimeProvider: CurrentTimeProvider
    val currentTimeZoneProvider: CurrentTimeZoneProvider
    val type: NewMeetingType
    val titleTextState: TextFieldState
    val passwordTextState: TextFieldState
    val confirmPasswordTextState: TextFieldState
    val state: NewMeetingState

    fun updateSelectedContact(selected: Boolean, contact: Contact) {}
    fun updateSelectedGroup(selected: Boolean, group: SearchGroup) {}
    fun updateSelectedEmail(selected: Boolean, email: String) {}
    fun confirmSelectedContacts() {}
    fun resetSelectedContacts() {}
    fun updateStartTime(startTime: Instant) {}
    fun updateEndTime(endTime: Instant) {}
    fun updateRepeatingInterval(interval: MeetingItem.RepeatingInterval?) {}
    fun onGenerateRandomPassword() {}
    fun submitCreation() {}
    fun submitUpdate() {}
    fun dismissCreationError() {}
    fun retrySavedMeetingSetup() {}
    fun retryUpdateConversationName(conversationId: ConversationId) {}

    companion object {
        const val MEETING_NAME_MAX_COUNT = 64
        const val GENERATED_PASSWORD_LENGTH = 8
    }

    fun hasUnsavedChanges(): Boolean = false
}

class NewMeetingViewModelPreview(
    override val type: NewMeetingType
) : NewMeetingViewModel {
    override val currentTimeProvider: CurrentTimeProvider = CurrentTimeProvider.Preview
    override val currentTimeZoneProvider: CurrentTimeZoneProvider = CurrentTimeZoneProvider.Preview
    override val titleTextState: TextFieldState = TextFieldState()
    override val passwordTextState: TextFieldState = TextFieldState()
    override val confirmPasswordTextState: TextFieldState = TextFieldState()
    override val state: NewMeetingState = initialState(currentTimeProvider, currentTimeZoneProvider).copy(
        meetingType = if (type == NewMeetingType.MeetNow) Meeting.Type.IMMEDIATE else Meeting.Type.SCHEDULED,
    )
}

@Suppress("TooManyFunctions", "LongParameterList")
@WireAssistedViewModelBinding(MeetingsManualViewModelFactoryGroup::class)
class NewMeetingViewModelImpl @AssistedInject constructor(
    @Assisted val navArgs: NewMeetingNavArgs,
    override val currentTimeProvider: CurrentTimeProvider,
    override val currentTimeZoneProvider: CurrentTimeZoneProvider,
    private val createNewMeeting: CreateNewMeetingUseCase,
    private val updateMeeting: UpdateMeetingUseCase,
    private val getNextUnfinishedMeetingOccurrence: GetNextUnfinishedMeetingOccurrenceUseCase,
    private val observeConversationMembers: ObserveConversationMembersUseCase,
    private val renameConversationUseCase: RenameConversationUseCase,
    private val contactMapper: ContactMapper,
    private val validatePassword: ValidatePasswordUseCase,
    private val validateEmail: ValidateEmailUseCase,
    private val generatePassword: RandomPassword,
    private val isMeetingsEnabledUseCase: IsMeetingsEnabledUseCase,
) : ActionsViewModel<NewMeetingViewActions>(), NewMeetingViewModel {
    @AssistedFactory
    interface Factory {
        fun create(navArgs: NewMeetingNavArgs): NewMeetingViewModelImpl
    }

    override val type: NewMeetingType = navArgs.type
    override val titleTextState: TextFieldState = TextFieldState()
    override val passwordTextState: TextFieldState = TextFieldState()
    override val confirmPasswordTextState: TextFieldState = TextFieldState()
    override var state: NewMeetingState by mutableStateOf(NewMeetingState.Loading)
        private set
    private var initialDraftState: NewMeetingState.Ready? = null
    private var initialDraftTitle = titleTextState.text.toString()

    private var initialEditSnapshot: EditSnapshot? = null

    init {
        observeTitleChanges()
        observePasswordChanges()
        loadInitialData()
    }

    private var saveCompleted = false
    private var savedMeetingRetry: SavedMeetingRetry? = null

    private fun NewMeetingState.Ready.toUpdateMeeting() = UpdateMeeting(
        title = titleTextState.text.trim().toString(),
        startTime = startTime,
        endTime = endTime,
        tzid = tzid,
        recurrence = repeatingInterval?.let { Meeting.Recurrence(it.frequency, it.interval.toLong(), null) },
        type = meetingType,
        invitedEmails = confirmedEmails.toList(),
        otherParticipants = confirmedContacts.map { UserId(it.id, it.domain) },
    )

    private fun loadInitialData() {
        viewModelScope.launch {
            try {
                var state = initialState(currentTimeProvider, currentTimeZoneProvider).copy(
                    meetingType = if (type == NewMeetingType.MeetNow) Meeting.Type.IMMEDIATE else Meeting.Type.SCHEDULED,
                )
                val meetingType = type
                if (meetingType is NewMeetingType.Edit) {
                    val meetingId = meetingType.id
                    if (meetingId == null || meetingId.value.isBlank() || meetingId.domain.isBlank()) {
                        this@NewMeetingViewModelImpl.state = state.copy(
                            submitError = NewMeetingState.SubmitError.InvalidEdit,
                        )
                        return@launch
                    }
                    val meetingOccurrence = getNextUnfinishedMeetingOccurrence(meetingId, currentTimeProvider())
                    if (meetingOccurrence != null) {
                        val contacts = observeConversationMembers(meetingOccurrence.meeting.conversationId).firstOrNull()?.let {
                            it.map { it.user }.filterIsInstance<OtherUser>().map { contactMapper.fromOtherUser(it) }.toPersistentSet()
                        } ?: persistentSetOf()
                        titleTextState.setTextAndPlaceCursorAtEnd(meetingOccurrence.meeting.title)
                        state = state.copy(
                            startTime = meetingOccurrence.occurrenceStartTime,
                            endTime = meetingOccurrence.occurrenceEndTime,
                            tzid = meetingOccurrence.meeting.tzid,
                            repeatingInterval = meetingOccurrence.meeting.recurrence?.toRepeatingInterval(),
                            meetingType = meetingOccurrence.meeting.type,
                            selectedIndividualContacts = contacts,
                            confirmedIndividualContacts = contacts,
                            selectedEmails = meetingOccurrence.meeting.invitedEmails.toPersistentSet(),
                            confirmedEmails = meetingOccurrence.meeting.invitedEmails.toPersistentSet(),
                        )
                    } else {
                        this@NewMeetingViewModelImpl.state = state.copy(
                            submitError = NewMeetingState.SubmitError.InvalidEdit,
                        )
                        return@launch
                    }
                    initialEditSnapshot = currentEditSnapshot(state)
                    state = state.withValidatedTitle().withValidatedTimes()
                }
                initialDraftState = state
                initialDraftTitle = titleTextState.text.toString()
                this@NewMeetingViewModelImpl.state = state.copy(
                    isGuestLinkSharingEnabled = isMeetingsEnabledUseCase.isGuestLinkSharingEnabled(),
                ).withValidatedContinueButton()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                this@NewMeetingViewModelImpl.state = NewMeetingState.Error
            }
        }
    }

    private inline fun updateReadyState(update: (NewMeetingState.Ready) -> NewMeetingState.Ready) {
        state = (state as? NewMeetingState.Ready)?.let(update) ?: return
    }

    private fun observeTitleChanges() {
        viewModelScope.launch {
            titleTextState.textAsFlow()
                .drop(1) // drop initial value to avoid showing error on start
                .collectLatest {
                    updateReadyState { it.withValidatedTitle() }
                }
        }
    }

    private fun observePasswordChanges() {
        viewModelScope.launch {
            combine(
                passwordTextState.textAsFlow(),
                confirmPasswordTextState.textAsFlow(),
                ::Pair,
            ).drop(1).collectLatest {
                clearPasswordError()
            }
        }
    }

    private fun clearPasswordError() {
        updateReadyState { state ->
            state.copy(
                invalidPassword = false,
                passwordsDoNotMatch = false,
            ).withValidatedContinueButton()
        }
    }

    override fun onGenerateRandomPassword() {
        val state = state as? NewMeetingState.Ready ?: return
        if (type !is NewMeetingType.Edit && state.isGuestLinkSharingEnabled) {
            val password = generatePassword(minLength = GENERATED_PASSWORD_LENGTH, maxLength = GENERATED_PASSWORD_LENGTH)
            passwordTextState.setTextAndPlaceCursorAtEnd(password)
            confirmPasswordTextState.setTextAndPlaceCursorAtEnd(password)
        }
    }

    private val NewMeetingState.Ready.optionalPassword: String?
        get() = passwordTextState.text.toString().takeIf {
            type !is NewMeetingType.Edit && isGuestLinkSharingEnabled && it.isNotEmpty()
        }

    private fun validateOptionalPassword(): Boolean {
        updateReadyState { it.withValidatedOptionalPassword() }
        return (state as? NewMeetingState.Ready)?.hasPasswordError == false
    }

    private fun NewMeetingState.Ready.withValidatedOptionalPassword(): NewMeetingState.Ready {
        val password = optionalPassword
        val passwordsDoNotMatch = type !is NewMeetingType.Edit && isGuestLinkSharingEnabled &&
                password.orEmpty() != confirmPasswordTextState.text.toString()
        return copy(
            invalidPassword = password?.let { !validatePassword(it).isValid } ?: false,
            passwordsDoNotMatch = passwordsDoNotMatch,
        ).withValidatedContinueButton()
    }

    override fun updateSelectedContact(selected: Boolean, contact: Contact) {
        updateReadyState { state ->
            if (selected) {
                state.copy(selectedIndividualContacts = (state.selectedIndividualContacts + contact).toPersistentSet())
            } else {
                val affectedGroups = state.selectedGroups.filter { group ->
                    group.members.any { it.id == contact.id && it.domain == contact.domain }
                }
                // A partially selected group becomes individual selections, preserving its other members.
                state.copy(
                    selectedGroups = (state.selectedGroups - affectedGroups.toSet()).toPersistentSet(),
                    selectedIndividualContacts = (state.selectedIndividualContacts + affectedGroups.flatMap { it.members })
                        .filterNot { it.id == contact.id && it.domain == contact.domain }
                        .distinctBy { it.id to it.domain }
                        .toPersistentSet(),
                )
            }
        }
    }

    override fun updateSelectedGroup(selected: Boolean, group: SearchGroup) {
        updateReadyState { state ->
            state.copy(
                selectedGroups = (state.selectedGroups.filterNot { it.id == group.id } + if (selected) listOf(group) else emptyList())
                    .toPersistentSet()
            )
        }
    }

    override fun updateSelectedEmail(selected: Boolean, email: String) {
        updateReadyState { state ->
            if (state.meetingType != Meeting.Type.SCHEDULED) return
            val trimmed = email.trim()
            if (selected) {
                if (!state.isGuestLinkSharingEnabled || !validateEmail(trimmed) ||
                    state.selectedEmails.any { it.equals(trimmed, ignoreCase = true) }
                ) {
                    return
                }
                state.copy(
                    selectedEmails = (state.selectedEmails + trimmed).toPersistentSet()
                )
            } else {
                state.copy(
                    selectedEmails = state.selectedEmails.filterNot { it.equals(trimmed, ignoreCase = true) }.toPersistentSet()
                )
            }
        }
    }

    override fun confirmSelectedContacts() {
        updateReadyState { state ->
            state.copy(
                confirmedGroups = state.selectedGroups,
                confirmedEmails = state.selectedEmails,
                confirmedIndividualContacts = state.selectedIndividualContacts,
            ).withValidatedContinueButton()
        }
    }

    override fun resetSelectedContacts() {
        updateReadyState { state ->
            state.copy(
                selectedGroups = state.confirmedGroups,
                selectedEmails = state.confirmedEmails,
                selectedIndividualContacts = state.confirmedIndividualContacts,
            )
        }
    }

    override fun updateStartTime(startTime: Instant) {
        updateReadyState { state ->
            val currentDuration = state.endTime - state.startTime
            val latestEndTime = startTime.latestEndTimeOnSameDay(currentTimeZoneProvider())
            val updatedEndTime = minOf(startTime.plus(currentDuration), latestEndTime)
            state.copy(
                startTime = startTime,
                // adjust end time based on the new start time but try to keep the same duration, unless it extends into the next day
                endTime = updatedEndTime,
            ).withValidatedTimes()
        }
    }

    override fun updateEndTime(endTime: Instant) {
        updateReadyState { state ->
            state.copy(
                endTime = endTime,
            ).withValidatedTimes()
        }
    }

    override fun updateRepeatingInterval(interval: MeetingItem.RepeatingInterval?) {
        updateReadyState { state ->
            state.copy(repeatingInterval = interval).withValidatedContinueButton()
        }
    }

    private fun validateTitle(): Boolean {
        updateReadyState { it.withValidatedTitle() }
        val state = state as? NewMeetingState.Ready ?: return false
        return state.titleError == null
    }

    private fun NewMeetingState.Ready.withValidatedTitle(): NewMeetingState.Ready {
        val titleError = when {
            titleTextState.text.trim().isEmpty() -> NewMeetingState.TitleError.TitleEmptyError
            titleTextState.text.trim().length > MEETING_NAME_MAX_COUNT -> NewMeetingState.TitleError.TitleExceedsLimitError
            else -> null
        }
        return copy(titleError = titleError).withValidatedContinueButton()
    }

    private fun validateStartAndEndTime(): Boolean {
        updateReadyState { it.withValidatedTimes() }
        val state = state as? NewMeetingState.Ready ?: return false
        return state.startTimeError == null && state.endTimeError == null
    }

    private fun NewMeetingState.Ready.withValidatedTimes(): NewMeetingState.Ready {
        val editing = type is NewMeetingType.Edit // for editing, we allow times in the past
        val startTimeError = when {
            !editing && startTime < currentTimeProvider() -> NewMeetingState.TimeError.StartTimeInPastError
            else -> null
        }
        val endTimeError = when {
            !editing && endTime < currentTimeProvider() -> NewMeetingState.TimeError.EndTimeInPastError
            endTime < startTime -> NewMeetingState.TimeError.EndTimeBeforeStartTimeError
            else -> null
        }
        return copy(startTimeError = startTimeError, endTimeError = endTimeError).withValidatedContinueButton()
    }

    private fun currentEditSnapshot(meetingState: NewMeetingState.Ready): EditSnapshot = EditSnapshot(
        title = titleTextState.text.trim().toString(),
        startTime = meetingState.startTime,
        endTime = meetingState.endTime,
        tzid = meetingState.tzid,
        repeatingInterval = meetingState.repeatingInterval,
        participantIds = meetingState.confirmedContacts.map { UserId(it.id, it.domain) }.toSet(),
        emails = meetingState.confirmedEmails.map { it.lowercase() }.toSet(),
    )

    private fun NewMeetingState.Ready.withValidatedContinueButton(): NewMeetingState.Ready {
        val hasChanges = type !is NewMeetingType.Edit || initialEditSnapshot?.let { it != currentEditSnapshot(this) } == true
        return copy(
            continueButtonEnabled = !isSubmitting && !saveCompleted && hasChanges && titleTextState.text.trim().isNotEmpty() &&
                titleError == null && startTimeError == null && endTimeError == null && !hasPasswordError
        )
    }

    override fun submitCreation() {
        viewModelScope.launch {
            if ((state as? NewMeetingState.Ready)?.isSubmitting != false || saveCompleted) return@launch
            val titleValid = validateTitle()
            val startAndEndTimeValid = when (type) {
                NewMeetingType.MeetNow -> {
                    val startTime = currentTimeProvider()
                    updateReadyState { it.copy(startTime = startTime, endTime = startTime.plus(1.hours)) }
                    true // for "meet now", we set the start time to the current time and end time to +1 hour, so it's already valid
                }

                NewMeetingType.Schedule -> validateStartAndEndTime()
                is NewMeetingType.Edit -> false
            }
            val passwordValid = validateOptionalPassword()
            val state = state as? NewMeetingState.Ready ?: return@launch
            if (titleValid && startAndEndTimeValid && passwordValid) {
                updateReadyState { it.copy(isSubmitting = true).withValidatedContinueButton() }
                val savedMeeting = state.toUpdateMeeting()
                val creationResult = createNewMeeting(
                    createMeeting = CreateMeeting(
                        title = titleTextState.text.trim().toString(),
                        startTime = state.startTime,
                        endTime = state.endTime,
                        tzid = state.tzid,
                        recurrence = state.repeatingInterval?.let { Meeting.Recurrence(it.frequency, it.interval.toLong(), null) },
                        type = state.meetingType,
                        password = state.optionalPassword,
                        invitedEmails = state.confirmedEmails.toList().takeIf { state.isGuestLinkSharingEnabled }.orEmpty(),
                        otherParticipants = state.confirmedContacts.map { UserId(it.id, it.domain) }
                    )
                )
                updateReadyState { it.copy(isSubmitting = false).withValidatedContinueButton() }
                when (creationResult) {
                    is CreateNewMeetingUseCase.Result.Success -> handleCreationSuccess(creationResult, savedMeeting)

                    is CreateNewMeetingUseCase.Result.Failure -> updateReadyState {
                        it.copy(submitError = NewMeetingState.SubmitError.Other)
                    }
                }
            }
        }
    }

    private suspend fun handleCreationSuccess(result: CreateNewMeetingUseCase.Result.Success, savedMeeting: UpdateMeeting) {
        saveCompleted = true
        when (result) {
            is CreateNewMeetingUseCase.Result.Success.Partial -> {
                savedMeetingRetry = SavedMeetingRetry(
                    meetingId = result.meetingId,
                    meeting = savedMeeting,
                    outcome = when (type) {
                        NewMeetingType.MeetNow -> NewMeetingResult.MeetNow(result.meetingId, result.conversationId)
                        else -> NewMeetingResult.Scheduled(result.meetingId)
                    },
                )
                updateReadyState {
                    it.copy(submitError = NewMeetingState.SubmitError.Saved(result.warning)).withValidatedContinueButton()
                }
            }
            is CreateNewMeetingUseCase.Result.Success.Complete -> {
                val outcome = when (type) {
                    NewMeetingType.MeetNow -> NewMeetingResult.MeetNow(result.meetingId, result.conversationId)
                    else -> NewMeetingResult.Scheduled(result.meetingId)
                }
                sendAction(NewMeetingViewActions.Success(outcome))
            }
        }
    }

    override fun submitUpdate() {
        val meetingType = type as? NewMeetingType.Edit
        val meetingId = meetingType?.id
        if (meetingId == null || (state as? NewMeetingState.Ready)?.submitError == NewMeetingState.SubmitError.InvalidEdit) {
            updateReadyState { it.copy(submitError = NewMeetingState.SubmitError.InvalidEdit) }
            return
        }
        viewModelScope.launch {
            if ((state as? NewMeetingState.Ready)?.isSubmitting != false || saveCompleted) return@launch
            updateReadyState { it.withValidatedTitle().withValidatedTimes() }
            val state = state as? NewMeetingState.Ready ?: return@launch
            if (state.continueButtonEnabled) {
                updateReadyState { it.copy(isSubmitting = true).withValidatedContinueButton() }
                val savedMeeting = state.toUpdateMeeting()
                val updateResult = updateMeeting(
                    meetingId = meetingId,
                    updateMeeting = savedMeeting
                )
                updateReadyState { it.copy(isSubmitting = false).withValidatedContinueButton() }
                when (updateResult) {
                    is UpdateMeetingUseCase.Result.Success.Complete -> sendAction(NewMeetingViewActions.Success(NewMeetingResult.Updated))
                    is UpdateMeetingUseCase.Result.Success.Partial -> {
                        saveCompleted = true
                        savedMeetingRetry = SavedMeetingRetry(meetingId, savedMeeting, NewMeetingResult.Updated)
                        updateReadyState {
                            it.copy(submitError = NewMeetingState.SubmitError.Saved(updateResult.warning)).withValidatedContinueButton()
                        }
                    }
                    is UpdateMeetingUseCase.Result.Failure -> updateReadyState {
                        it.copy(
                            submitError = when (updateResult) {
                                is UpdateMeetingUseCase.Result.Failure.UpdateConversationNameFailure ->
                                    NewMeetingState.SubmitError.UpdateConversationNameFailure(updateResult.conversationId)

                                else -> NewMeetingState.SubmitError.Other
                            }
                        )
                    }
                }
            }
        }
    }

    override fun retrySavedMeetingSetup() {
        viewModelScope.launch {
            val state = state as? NewMeetingState.Ready ?: return@launch
            val retry = savedMeetingRetry ?: return@launch
            if (state.isSubmitting || state.submitError !is NewMeetingState.SubmitError.Saved) return@launch
            updateReadyState { it.copy(isSubmitting = true).withValidatedContinueButton() }
            try {
                when (val result = updateMeeting(retry.meetingId, retry.meeting)) {
                    UpdateMeetingUseCase.Result.Success.Complete -> {
                        savedMeetingRetry = null
                        updateReadyState { it.copy(submitError = null) }
                        sendAction(NewMeetingViewActions.Success(retry.outcome))
                    }
                    is UpdateMeetingUseCase.Result.Success.Partial -> updateReadyState {
                        it.copy(submitError = NewMeetingState.SubmitError.Saved(result.warning))
                    }
                    // Keep the saved warning and retry context even if the recovery request fails before saving.
                    is UpdateMeetingUseCase.Result.Failure -> Unit
                }
            } finally {
                updateReadyState { it.copy(isSubmitting = false).withValidatedContinueButton() }
            }
        }
    }

    override fun retryUpdateConversationName(conversationId: ConversationId) {
        viewModelScope.launch {
            if ((state as? NewMeetingState.Ready)?.isSubmitting != false) return@launch
            updateReadyState { it.copy(isSubmitting = true).withValidatedContinueButton() }
            renameConversationUseCase(conversationId = conversationId, conversationName = titleTextState.text.trim().toString()).let {
                updateReadyState { it.copy(isSubmitting = false).withValidatedContinueButton() }
                when (it) {
                    is RenamingResult.Failure ->
                        updateReadyState {
                            it.copy(submitError = NewMeetingState.SubmitError.UpdateConversationNameFailure(conversationId))
                        }

                    RenamingResult.Success -> sendAction(NewMeetingViewActions.Success(NewMeetingResult.Updated))
                }
            }
        }
    }

    override fun dismissCreationError() {
        if ((state as? NewMeetingState.Ready)?.isSubmitting == true) return
        val submitError = (state as? NewMeetingState.Ready)?.submitError
        val shouldClose = submitError is NewMeetingState.SubmitError.Saved || submitError == NewMeetingState.SubmitError.InvalidEdit
        updateReadyState { it.copy(submitError = null) }
        if (shouldClose) {
            viewModelScope.launch {
                sendAction(NewMeetingViewActions.Close)
            }
        }
    }

    override fun hasUnsavedChanges(): Boolean {
        val state = state as? NewMeetingState.Ready
        val initialDraft = initialDraftState
        if (state == null || initialDraft == null) return false
        return titleTextState.text.toString() != initialDraftTitle ||
            state.startTime != initialDraft.startTime || state.endTime != initialDraft.endTime ||
            state.repeatingInterval != initialDraft.repeatingInterval ||
            state.confirmedContacts != initialDraft.confirmedContacts ||
            state.confirmedEmails != initialDraft.confirmedEmails
    }
}

private data class SavedMeetingRetry(val meetingId: MeetingId, val meeting: UpdateMeeting, val outcome: NewMeetingResult)

private data class EditSnapshot(
    val title: String,
    val startTime: Instant,
    val endTime: Instant,
    val tzid: String,
    val repeatingInterval: MeetingItem.RepeatingInterval?,
    val participantIds: Set<UserId>,
    val emails: Set<String>,
)

internal fun getNextFullHour(now: Instant, timeZone: TimeZone): Instant {
    val futureHour = now.plus(1, DateTimeUnit.HOUR, timeZone)
    val localFuture = futureHour.toLocalDateTime(timeZone)
    return LocalDateTime(
        year = localFuture.year,
        monthNumber = localFuture.monthNumber,
        dayOfMonth = localFuture.dayOfMonth,
        hour = localFuture.hour,
        minute = 0,
        second = 0,
        nanosecond = 0
    ).toInstant(timeZone)
}

// Find the latest possible end time on the same day as the given Instant, in the given time zone.
// The latest possible end time is 23:59:00 on the same day in the given time zone.
private fun Instant.latestEndTimeOnSameDay(timeZone: TimeZone): Instant {
    val localStartTime = toLocalDateTime(timeZone)
    return LocalDateTime(
        year = localStartTime.year,
        monthNumber = localStartTime.monthNumber,
        dayOfMonth = localStartTime.dayOfMonth,
        hour = 23,
        minute = 59,
        second = 0,
        nanosecond = 0
    ).toInstant(timeZone)
}

@Stable
sealed interface NewMeetingState {
    data object Loading : NewMeetingState
    data object Error : NewMeetingState

    @Stable
    data class Ready(
        val selectedIndividualContacts: ImmutableSet<Contact> = persistentSetOf(),
        val confirmedIndividualContacts: ImmutableSet<Contact> = persistentSetOf(),
        val selectedGroups: ImmutableSet<SearchGroup> = persistentSetOf(),
        val confirmedGroups: ImmutableSet<SearchGroup> = persistentSetOf(),
        val selectedEmails: ImmutableSet<String> = persistentSetOf(),
        val confirmedEmails: ImmutableSet<String> = persistentSetOf(),
        val continueButtonEnabled: Boolean = false,
        val titleError: TitleError? = null,
        val invalidPassword: Boolean = false,
        val passwordsDoNotMatch: Boolean = false,
        val isGuestLinkSharingEnabled: Boolean = false,
        val startTime: Instant,
        val startTimeError: TimeError? = null,
        val endTime: Instant,
        val endTimeError: TimeError? = null,
        val tzid: String,
        val repeatingInterval: MeetingItem.RepeatingInterval? = null,
        val meetingType: Meeting.Type = Meeting.Type.SCHEDULED,
        val submitError: SubmitError? = null,
        val isSubmitting: Boolean = false,
    ) : NewMeetingState {
        val hasPasswordError: Boolean get() = invalidPassword || passwordsDoNotMatch

        val selectedContacts: ImmutableSet<Contact> = mergeContacts(selectedIndividualContacts, selectedGroups)
        val confirmedContacts: ImmutableSet<Contact> = mergeContacts(confirmedIndividualContacts, confirmedGroups)

        private fun mergeContacts(
            individualContacts: ImmutableSet<Contact>,
            groups: ImmutableSet<SearchGroup>,
        ): ImmutableSet<Contact> = (individualContacts + groups.flatMap { it.members })
            .distinctBy { it.id to it.domain }
            .toPersistentSet()
    }

    @Stable
    sealed interface TitleError {
        data object TitleEmptyError : TitleError
        data object TitleExceedsLimitError : TitleError
    }

    sealed interface TimeError {
        data object StartTimeInPastError : TimeError
        data object EndTimeInPastError : TimeError
        data object EndTimeBeforeStartTimeError : TimeError
    }

    sealed interface SubmitError {
        data class UpdateConversationNameFailure(val conversationId: ConversationId) : SubmitError
        data class Saved(val warning: MeetingSaveWarning) : SubmitError
        data object InvalidEdit : SubmitError
        data object Other : SubmitError
    }

    companion object {
        fun initialState(currentTimeProvider: CurrentTimeProvider, currentTimeZoneProvider: CurrentTimeZoneProvider): Ready {
            val startTime = getNextFullHour(currentTimeProvider(), currentTimeZoneProvider())
            return Ready(
                startTime = startTime,
                endTime = startTime.plus(1.hours),
                tzid = currentTimeZoneProvider().id,
            )
        }
    }
}

sealed interface NewMeetingViewActions {
    data object Close : NewMeetingViewActions
    data class Success(val result: NewMeetingResult) : NewMeetingViewActions
}
