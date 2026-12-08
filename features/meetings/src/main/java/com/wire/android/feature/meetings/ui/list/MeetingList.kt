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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.wire.android.feature.meetings.R
import com.wire.android.feature.meetings.model.MeetingHeader
import com.wire.android.feature.meetings.model.MeetingItem
import com.wire.android.feature.meetings.model.MeetingListItem
import com.wire.android.feature.meetings.ui.MeetingsTabItem
import com.wire.android.feature.meetings.ui.meetingListViewModel
import com.wire.android.feature.meetings.ui.util.PreviewMultipleThemes
import com.wire.android.ui.common.button.WireSecondaryButton
import com.wire.android.ui.common.dimensions
import com.wire.android.ui.common.rowitem.EmptyListArrowFooter
import com.wire.android.ui.common.rowitem.EmptyListContent
import com.wire.android.ui.common.rowitem.LoadingListContent
import com.wire.android.ui.theme.WireTheme
import com.wire.android.util.ui.collectAsLazyPagingItemsWithLifecycle
import com.wire.android.util.ui.keepOnTopWhenNotScrolled
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.id.MeetingId
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingList(
    type: MeetingsTabItem,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    lazyListState: LazyListState = rememberLazyListState(),
    openMeetingOptions: (occurrenceId: String) -> Unit = {},
    startCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit = { _, _ -> },
    joinCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit = { _, _ -> },
    returnToCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit = { _, _ -> },
) {
    val meetingListViewModel: MeetingListViewModel = when {
        LocalInspectionMode.current -> remember(type) { MeetingListViewModelPreview(type = type) }
        else -> meetingListViewModel(type)
    }
    val displayTimeZone by meetingListViewModel.displayTimeZoneFlow.collectAsStateWithLifecycle()
    val canCreateMeetings by meetingListViewModel.canCreateMeetingsFlow.collectAsStateWithLifecycle()
    val loadingState by meetingListViewModel.loadingState.collectAsStateWithLifecycle()
    val lazyPagingItems = meetingListViewModel.meetings.collectAsLazyPagingItemsWithLifecycle()
    val hasError = loadingState == MeetingListLoadingState.ERROR || lazyPagingItems.loadState.hasError
    val showLoadingContent = lazyPagingItems.isLoading(loadingState)

    PullToRefreshBox(
        isRefreshing = loadingState == MeetingListLoadingState.REFRESHING,
        onRefresh = meetingListViewModel::onRefreshList,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize()) {
            if (hasError) {
                MeetingListErrorContent(
                    onRetry = {
                        if (loadingState == MeetingListLoadingState.ERROR) meetingListViewModel.onRefreshList()
                        lazyPagingItems.retry()
                    },
                )
            }
            when {
                showLoadingContent -> LoadingListContent(
                    modifier = Modifier.fillMaxSize()
                )

                lazyPagingItems.itemCount == 0 && hasError -> Unit

                lazyPagingItems.itemCount == 0 -> EmptyMeetingListContent(
                    type = type,
                    canCreateMeetings = canCreateMeetings,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                )

                else -> MeetingItemsList(
                    lazyPagingItems = lazyPagingItems,
                    displayTimeZone = displayTimeZone,
                    lazyListState = lazyListState,
                    contentPadding = contentPadding,
                    openMeetingOptions = openMeetingOptions,
                    startCall = startCall,
                    joinCall = joinCall,
                    returnToCall = returnToCall,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    LaunchedEffect(type, lazyPagingItems.loadState, lazyPagingItems.itemCount) {
        if (lazyPagingItems.loadState.isIdle && !lazyPagingItems.loadState.hasError) {
            meetingListViewModel.onInitialListLoaded(shouldMakeInitialSync = lazyPagingItems.itemCount == 0)
        }
    }
}

@Composable
private fun MeetingListErrorContent(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(dimensions().spacing16x),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.meetings_list_refresh_error),
            textAlign = TextAlign.Center,
        )
        WireSecondaryButton(
            text = stringResource(R.string.meetings_retry),
            onClick = onRetry,
            fillMaxWidth = false,
            minSize = DpSize(dimensions().spacing32x, dimensions().spacing16x),
        )
    }
}

@Composable
private fun MeetingItemsList(
    lazyPagingItems: LazyPagingItems<MeetingListItem>,
    displayTimeZone: TimeZone,
    lazyListState: LazyListState,
    contentPadding: PaddingValues,
    openMeetingOptions: (occurrenceId: String) -> Unit,
    startCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit,
    joinCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit,
    returnToCall: (conversationId: ConversationId, meetingId: MeetingId) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = lazyListState,
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        item(key = "meeting_reminders", contentType = "meeting_reminders") {
            MeetingRemindersCard(modifier = Modifier.padding(dimensions().spacing16x))
        }
        items(
            count = lazyPagingItems.itemCount,
            key = lazyPagingItems.itemKey {
                when (it) {
                    is MeetingHeader.Ongoing -> "separator_ongoing"
                    is MeetingHeader.Day -> "separator_day_${it.time.toEpochMilliseconds()}"
                    is MeetingHeader.DayAndHour -> "separator_day_and_hour_${it.time.toEpochMilliseconds()}"
                    is MeetingHeader.Hour -> "separator_hour_${it.time.toEpochMilliseconds()}"
                    is MeetingItem -> it.occurrenceId
                }
            },
            contentType = lazyPagingItems.itemContentType {
                when (it) {
                    is MeetingHeader -> "header"
                    is MeetingItem -> "item"
                }
            },
        ) { index ->
            lazyPagingItems[index]?.let { item ->
                when (item) {
                    is MeetingHeader -> MeetingHeader(
                        header = item,
                        displayTimeZone = displayTimeZone,
                        modifier = Modifier.animateItem()
                    )

                    is MeetingItem -> MeetingItem(
                        meeting = item,
                        displayTimeZone = displayTimeZone,
                        modifier = Modifier.animateItem(),
                        openMeetingOptions = openMeetingOptions,
                        startCall = startCall,
                        joinCall = joinCall,
                        returnToCall = returnToCall,
                    )
                }
            }
        }
        if (lazyPagingItems.shouldShowLoadMore()) {
            item(key = "footer_load_more", contentType = "footer_load_more") {
                MeetingLoadMoreFooter()
            }
        }
        Snapshot.withoutReadObservation {
            keepOnTopWhenNotScrolled(lazyListState)
        }
    }
}

@Composable
private fun EmptyMeetingListContent(
    type: MeetingsTabItem,
    modifier: Modifier = Modifier,
    canCreateMeetings: Boolean = false,
) {
    Column(modifier = modifier.fillMaxSize()) {
        MeetingRemindersCard(modifier = Modifier.padding(dimensions().spacing16x))
        EmptyListContent(
            title = when {
                !canCreateMeetings -> null
                type == MeetingsTabItem.NEXT -> stringResource(R.string.meetings_empty_title_next)
                else -> stringResource(R.string.meetings_empty_title_past)
            },
            text = when {
                !canCreateMeetings -> stringResource(R.string.meetings_empty_text_disabled)
                type == MeetingsTabItem.NEXT -> stringResource(R.string.meetings_empty_text_next)
                else -> stringResource(R.string.meetings_empty_text_past)
            },
            footer = {
                if (canCreateMeetings && type == MeetingsTabItem.NEXT) EmptyListArrowFooter()
            },
            modifier = Modifier.weight(1f),
        )
    }
}

private fun LazyPagingItems<MeetingListItem>.shouldShowLoadMore(): Boolean {
    val endOfPaginationReached = (loadState.append as? LoadState.NotLoading)?.endOfPaginationReached ?: false
    return !endOfPaginationReached && loadState.refresh !is LoadState.Loading && loadState.append !is LoadState.Error
}

@Composable
private fun LazyPagingItems<MeetingListItem>.isLoading(loadingState: MeetingListLoadingState): Boolean {
    var initialLoadCompleted by remember { mutableStateOf(false) }
    if (loadState.refresh !is LoadState.Loading) {
        initialLoadCompleted = true
    }
    val pagingIsLoading = !initialLoadCompleted && loadState.refresh == LoadState.Loading && itemCount == 0
    return pagingIsLoading || when (loadingState) {
        MeetingListLoadingState.INITIAL_SYNCING -> true
        MeetingListLoadingState.INITIAL_LOADING -> itemCount == 0 && !loadState.hasError
        MeetingListLoadingState.REFRESHING -> itemCount == 0
        MeetingListLoadingState.READY, MeetingListLoadingState.ERROR -> false
    }
}

@PreviewMultipleThemes
@Composable
fun MeetingListErrorPreview() = WireTheme {
    MeetingListErrorContent(onRetry = {})
}

@PreviewMultipleThemes
@Composable
fun MeetingListDisabledEmptyPreview() = WireTheme {
    EmptyMeetingListContent(type = MeetingsTabItem.NEXT, canCreateMeetings = false)
}

@PreviewMultipleThemes
@Composable
fun MeetingListNextEmptyPreview() = WireTheme {
    EmptyMeetingListContent(type = MeetingsTabItem.NEXT, canCreateMeetings = true)
}

@PreviewMultipleThemes
@Composable
fun MeetingListPastEmptyPreview() = WireTheme {
    EmptyMeetingListContent(type = MeetingsTabItem.PAST, canCreateMeetings = true)
}

@PreviewMultipleThemes
@Composable
fun MeetingListNextPreview() = WireTheme {
    MeetingList(type = MeetingsTabItem.NEXT)
}

@PreviewMultipleThemes
@Composable
fun MeetingListPastPreview() = WireTheme {
    MeetingList(type = MeetingsTabItem.PAST)
}
