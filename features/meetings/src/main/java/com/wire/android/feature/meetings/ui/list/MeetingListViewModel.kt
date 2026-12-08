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
package com.wire.android.feature.meetings.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.wire.android.di.CurrentAccount
import com.wire.android.di.metro.WireAssistedViewModelBinding
import com.wire.android.feature.meetings.mapper.toMeetingItem
import com.wire.android.feature.meetings.mapper.toOngoingCallStatus
import com.wire.android.feature.meetings.model.MeetingHeader
import com.wire.android.feature.meetings.model.MeetingItem
import com.wire.android.feature.meetings.model.MeetingListItem
import com.wire.android.feature.meetings.ui.MeetingsManualViewModelFactoryGroup
import com.wire.android.feature.meetings.ui.MeetingsTabItem
import com.wire.android.feature.meetings.ui.mock.MeetingMocksProvider
import com.wire.android.feature.meetings.ui.usecase.GetPaginatedFlowOfMeetingsUseCase
import com.wire.android.feature.meetings.ui.util.SystemTimeObserver
import com.wire.android.util.CurrentTimeProvider
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.android.util.time.CurrentTimeZoneProvider
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.call.usecase.ObserveActiveCallsUseCase
import com.wire.kalium.logic.feature.meeting.SyncMeetingsUseCase
import com.wire.kalium.logic.feature.user.ObserveIsMeetingsEnabledUseCase
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

interface MeetingListViewModel {
    val currentTimeProvider: CurrentTimeProvider
    val currentTimeZoneProvider: CurrentTimeZoneProvider
    val displayTimeZoneFlow: StateFlow<TimeZone>
    val canCreateMeetingsFlow: StateFlow<Boolean> get() = MutableStateFlow(false)
    val meetings: Flow<PagingData<MeetingListItem>> get() = flowOf()
    val loadingState: StateFlow<MeetingListLoadingState> get() = MutableStateFlow(MeetingListLoadingState.READY)
    fun onInitialListLoaded(shouldMakeInitialSync: Boolean) {}
    fun onRefreshList() {}
}

class MeetingListViewModelPreview(type: MeetingsTabItem) : MeetingListViewModel {
    override val canCreateMeetingsFlow: StateFlow<Boolean> = MutableStateFlow(true)
    override val currentTimeProvider: CurrentTimeProvider = CurrentTimeProvider.Preview
    override val currentTimeZoneProvider: CurrentTimeZoneProvider = CurrentTimeZoneProvider.Preview
    override val displayTimeZoneFlow: StateFlow<TimeZone> = MutableStateFlow(currentTimeZoneProvider())
    private val meetingMocksProvider = MeetingMocksProvider(currentTimeProvider)
    override val meetings: Flow<PagingData<MeetingListItem>> = MutableStateFlow(
        meetingMocksProvider.getItems(type)
            .toPagingDataWithLoadState(false).insertHeaders(
                type = type,
                timeZone = currentTimeZoneProvider(),
                today = currentTimeProvider().toLocalDateTime(currentTimeZoneProvider()).date
            )
    )
}

@Suppress("LongParameterList")
@WireAssistedViewModelBinding(MeetingsManualViewModelFactoryGroup::class)
class MeetingListViewModelImpl @AssistedInject constructor(
    @Assisted val type: MeetingsTabItem,
    @CurrentAccount private val selfUserId: UserId,
    override val currentTimeProvider: CurrentTimeProvider,
    override val currentTimeZoneProvider: CurrentTimeZoneProvider,
    systemTimeObserver: SystemTimeObserver,
    getMeetingsPaginated: GetPaginatedFlowOfMeetingsUseCase,
    observeActiveCalls: ObserveActiveCallsUseCase,
    private val syncMeetings: SyncMeetingsUseCase,
    private val dispatcher: DispatcherProvider,
    observeIsMeetingsEnabled: ObserveIsMeetingsEnabledUseCase,
) : ViewModel(), MeetingListViewModel {
    private val _loadingState = MutableStateFlow(MeetingListLoadingState.INITIAL_LOADING)
    override val loadingState: StateFlow<MeetingListLoadingState> = _loadingState

    override fun onInitialListLoaded(shouldMakeInitialSync: Boolean) {
        when {
            _loadingState.value != MeetingListLoadingState.INITIAL_LOADING -> return
            shouldMakeInitialSync -> {
                _loadingState.value = MeetingListLoadingState.INITIAL_SYNCING
                performSync()
            }
            else -> _loadingState.value = MeetingListLoadingState.READY
        }
    }

    override fun onRefreshList() {
        if (_loadingState.value != MeetingListLoadingState.REFRESHING && _loadingState.value != MeetingListLoadingState.INITIAL_SYNCING) {
            _loadingState.value = MeetingListLoadingState.REFRESHING
            performSync()
        }
    }

    private fun performSync() {
        viewModelScope.launch(dispatcher.io()) {
            _loadingState.value = when (syncMeetings()) {
                SyncMeetingsUseCase.Result.Success -> MeetingListLoadingState.READY
                is SyncMeetingsUseCase.Result.Failure -> MeetingListLoadingState.ERROR
            }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(type: MeetingsTabItem): MeetingListViewModelImpl
    }

    // Drives paging refreshes and the display timezone; updated while meetings is collected.
    private val localDateAndTimeZoneFlow = MutableStateFlow(
        currentTimeZoneProvider().let { timeZone ->
            currentTimeProvider().toLocalDateTime(timeZone).date to timeZone
        }
    )

    private val currentTimeAndTimeZoneFlow = systemTimeObserver()
        .map { currentTimeProvider() to currentTimeZoneProvider() }
        .onStart { emit(currentTimeProvider() to currentTimeZoneProvider()) }
        .onEach { (currentTime, timeZone) ->
            localDateAndTimeZoneFlow.value = currentTime.toLocalDateTime(timeZone).date to timeZone
        }

    override val displayTimeZoneFlow: StateFlow<TimeZone> = localDateAndTimeZoneFlow
        .map { (_, timeZone) -> timeZone }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), localDateAndTimeZoneFlow.value.second)

    override val canCreateMeetingsFlow: StateFlow<Boolean> = flow { emitAll(observeIsMeetingsEnabled()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), false)

    private val pagingDataFlow = localDateAndTimeZoneFlow // refresh whole list when local date or time zone changes
        .flatMapLatest {
            getMeetingsPaginated(type = type)
        }
        .flowOn(dispatcher.io())
        .cachedIn(viewModelScope)

    override val meetings: Flow<PagingData<MeetingListItem>> = combine(
        pagingDataFlow,
        observeActiveCalls(), // update item statuses when active calls change
        currentTimeAndTimeZoneFlow // update item statuses on every minute tick or when system date/time/timezone changes
    ) { pagingData, activeCalls, _ ->
        val currentTime = currentTimeProvider()
        val currentTimeZone = currentTimeZoneProvider()
        pagingData
            .map { item ->
                val activeCall = activeCalls.find { it.conversationId == item.meeting.conversationId }
                item.toMeetingItem(
                    time = currentTime,
                    ongoingCallStatus = activeCall?.toOngoingCallStatus(),
                    selfUserId = selfUserId
                )
            }
            .insertHeaders(type = type, timeZone = currentTimeZone, today = currentTime.toLocalDateTime(currentTimeZone).date)
    }.shareIn(scope = viewModelScope, started = SharingStarted.WhileSubscribed(), replay = 1)
}

/** Generates a header between two MeetingItems if needed. The list is assumed to be sorted by start time. */
@Suppress("CyclomaticComplexMethod", "LongParameterList")
private fun generateHeader(
    before: MeetingItem?,
    after: MeetingItem?,
    timeZone: TimeZone,
    today: LocalDate,
    ongoingEnabled: Boolean = false,
    hoursEnabled: Boolean = false,
): MeetingHeader? {
    val beforeLocalTime = before?.status?.startTime?.toLocalDateTime(timeZone)
    val afterLocalTime = after?.status?.startTime?.toLocalDateTime(timeZone)
    val relativeDay = afterLocalTime?.date?.relativeTo(today) ?: MeetingHeader.RelativeDay.Other
    val beforeStatusOngoing = before?.status is MeetingItem.Status.Ongoing
    val afterStatusOngoing = after?.status is MeetingItem.Status.Ongoing
    return when {
        // If the next meeting is ongoing and the previous one is not, start new "Ongoing" section if enabled.
        ongoingEnabled && !beforeStatusOngoing && afterStatusOngoing -> MeetingHeader.Ongoing

        // If the previous meeting is ongoing in "Ongoing" section and the next one is not, start new "Day" section, add "Hour" if enabled.
        ongoingEnabled && afterLocalTime != null && beforeStatusOngoing && !afterStatusOngoing -> when {
            hoursEnabled -> MeetingHeader.DayAndHour(time = afterLocalTime.headerDayHourTime(timeZone), relativeDay = relativeDay)
            else -> MeetingHeader.Day(time = afterLocalTime.headerDayHourTime(timeZone), relativeDay = relativeDay)
        }

        // If the next meeting is on a different day than the previous one, start a new "Day" section, add "Hour" if enabled.
        afterLocalTime != null && beforeLocalTime?.date != afterLocalTime.date -> when {
            hoursEnabled -> MeetingHeader.DayAndHour(time = afterLocalTime.headerDayHourTime(timeZone), relativeDay = relativeDay)
            else -> MeetingHeader.Day(time = afterLocalTime.headerDayHourTime(timeZone), relativeDay = relativeDay)
        }

        // If the next meeting is on the same day but a different hour than the previous one, add an "Hour" header if enabled.
        hoursEnabled && afterLocalTime != null && beforeLocalTime?.hour != afterLocalTime.hour ->
            MeetingHeader.Hour(time = afterLocalTime.headerDayHourTime(timeZone))

        // Otherwise, no header is added.
        else -> null
    }
}

/** Extension function to create a header time at the start of the hour of the meeting's start time. */
private fun LocalDateTime.headerDayHourTime(timeZone: TimeZone) = date.atTime(hour, 0, 0).toInstant(timeZone)

/** Extension function to convert a list of MeetingItems to PagingData of MeetingItems with load states. */
private fun List<MeetingItem>.toPagingDataWithLoadState(appendLoading: Boolean): PagingData<MeetingItem> =
    PagingData.from(
        data = this,
        sourceLoadStates = LoadStates(
            refresh = LoadState.NotLoading(true),
            prepend = LoadState.NotLoading(true),
            append = if (appendLoading) LoadState.Loading else LoadState.NotLoading(true),
        )
    )

/** Extension function to insert headers into a PagingData stream of MeetingItems based on the given type. */
private fun PagingData<MeetingItem>.insertHeaders(
    type: MeetingsTabItem,
    timeZone: TimeZone,
    today: LocalDate,
): PagingData<MeetingListItem> =
    insertSeparators { before, after ->
        when (type) {
            MeetingsTabItem.NEXT -> generateHeader(before = before, after = after, timeZone = timeZone, today = today)
            MeetingsTabItem.PAST -> null // No headers for past meetings
        }
    }

enum class MeetingListLoadingState { INITIAL_LOADING, INITIAL_SYNCING, READY, REFRESHING, ERROR }

private fun LocalDate.relativeTo(today: LocalDate): MeetingHeader.RelativeDay = when (this) {
    today -> MeetingHeader.RelativeDay.Today
    today.plus(1, DateTimeUnit.DAY) -> MeetingHeader.RelativeDay.Tomorrow
    today.minus(1, DateTimeUnit.DAY) -> MeetingHeader.RelativeDay.Yesterday
    else -> MeetingHeader.RelativeDay.Other
}
