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
package com.wire.android.feature.cells.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.wire.android.feature.cells.R
import com.wire.android.feature.cells.ui.common.ErrorScreen
import com.wire.android.feature.cells.ui.common.LoadingScreen
import com.wire.android.feature.cells.ui.common.WireCellErrorDialog
import com.wire.android.feature.cells.ui.dialog.DeleteConfirmationDialog
import com.wire.android.feature.cells.ui.dialog.NodeActionsBottomSheet
import com.wire.android.feature.cells.ui.model.CellNodeUi
import com.wire.android.feature.cells.ui.movetofolder.NodeToMove
import com.wire.android.feature.cells.ui.publiclink.PublicLinkScreenData
import com.wire.android.feature.cells.ui.recyclebin.RestoreConfirmationDialog
import com.wire.android.feature.cells.ui.recyclebin.RestoreParentFolderConfirmationDialog
import com.wire.android.feature.cells.ui.recyclebin.UnableToRestoreDialog
import com.wire.android.feature.cells.ui.search.sort.SortBy
import com.wire.android.feature.cells.ui.shortcut.DriveShortcuts
import com.wire.android.util.CustomTabsHelper
import com.wire.android.util.SupportPage
import com.wire.android.ui.common.HandleActions
import com.wire.android.ui.common.dimensions
import com.wire.android.ui.common.preview.MultipleThemePreviews
import com.wire.android.ui.common.snackbar.LocalSnackbarHostState
import com.wire.android.ui.common.typography
import com.wire.android.ui.theme.WireTheme
import com.wire.android.ui.theme.wireTypography
import com.wire.android.util.supportUrlResource
import com.wire.kalium.cells.domain.paging.FileListLoadError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Suppress("CyclomaticComplexMethod")
@Composable
internal fun CellScreenContent(
    actionsFlow: Flow<CellViewAction>,
    pagingListItems: LazyPagingItems<CellNodeUi>,
    sendIntent: (CellViewIntent) -> Unit,
    openFolder: (String, String, String?) -> Unit,
    menuState: Flow<MenuOptions?>,
    showPublicLinkScreen: (PublicLinkScreenData) -> Unit,
    showRenameScreen: (CellNodeUi) -> Unit,
    showMoveToFolderScreen: (String, String, String) -> Unit,
    showBulkMoveToFolderScreen: (String, List<NodeToMove>) -> Unit,
    showAddRemoveTagsScreen: (CellNodeUi) -> Unit,
    isRefreshing: State<Boolean>,
    onRefresh: () -> Unit,
    isRestoreInProgress: Boolean,
    isDeleteInProgress: Boolean,
    modifier: Modifier = Modifier,
    showViewerOnlyIcon: Boolean = false,
    showItemMenu: Boolean = true,
    isRecycleBin: Boolean = false,
    isAllFiles: Boolean = false,
    isSearchResult: Boolean = false,
    isOffline: Boolean = false,
    isPullToRefreshEnabled: Boolean = true,
    lazyListState: LazyListState = rememberLazyListState(),
    retryEditNodeError: (String, Boolean) -> Unit = { _, _ -> },
    showVersionHistoryScreen: (String, String) -> Unit = { _, _ -> },
    showDetailsScreen: (CellNodeUi) -> Unit = {},
    showImageViewer: (CellNodeUi.File) -> Unit = {},
    showVideoViewer: (CellNodeUi.File) -> Unit = {},
    showAudioPlayer: (CellNodeUi.File) -> Unit = {},
    showPdfViewer: (CellNodeUi.File) -> Unit = {},
    showUploadStatusBottomSheet: () -> Unit = {},
    fileReadyFlow: Flow<CellNodeUi.File>? = emptyFlow(),
    sortBy: SortBy = SortBy.Default,
    selectedNodeIds: Set<String> = emptySet(),
    isSelectionEnabled: Boolean = false,
    isOfflineOnly: Boolean = false,
) {

    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val snackbarHostState = LocalSnackbarHostState.current
    val fileReadyActionLabel = stringResource(R.string.file_open_snackbar_action)
    val fileReadyMessageFormat = stringResource(R.string.file_open_snackbar_message)

    var deleteConfirmation by remember { mutableStateOf<Pair<CellNodeUi, Boolean>?>((null)) }
    var restoreConfirmation by remember { mutableStateOf<CellNodeUi?>(null) }
    var showRestoreError by remember { mutableStateOf<ShowUnableToRestoreDialog?>(null) }
    var restoreParentFolderConfirmation by remember { mutableStateOf<CellNodeUi?>(null) }
    var editNodeError by remember { mutableStateOf<ShowEditErrorDialog?>(null) }
    var menu by remember { mutableStateOf<MenuOptions?>(null) }

    when {
        pagingListItems.isLoading() -> LoadingScreen(modifier = modifier)
        pagingListItems.isError() -> {
            val error = (pagingListItems.loadState.refresh as? LoadState.Error)?.error
            ErrorScreen(
                modifier = modifier,
                isConnectionError = (error as? FileListLoadError)?.isConnectionError ?: false,
                onRetry = { pagingListItems.retry() }
            )
        }

        pagingListItems.itemCount == 0 -> EmptyScreen(
            modifier = modifier,
            isSearchResult = isSearchResult,
            isAllFiles = isAllFiles,
            isRecycleBin = isRecycleBin,
            isOfflineOnly = isOfflineOnly,
        )

        else ->
            CellFilesScreen(
                modifier = modifier,
                isPullToRefreshEnabled = isPullToRefreshEnabled,
                lazyListState = lazyListState,
                cellNodes = pagingListItems,
                onItemClick = { sendIntent(CellViewIntent.OnItemClick(it)) },
                onItemMenuClick = { sendIntent(CellViewIntent.OnItemMenuClick(it)) },
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                showConversationName = showsConversationName(isOffline, isAllFiles, isRecycleBin, isSearchResult),
                showViewerOnlyIcon = showViewerOnlyIcon,
                showItemMenu = showItemMenu,
                sortBy = sortBy,
                selectedNodeIds = selectedNodeIds,
                onItemLongClick = if (isSelectionEnabled) {
                    { sendIntent(CellViewIntent.OnItemLongClick(it)) }
                } else {
                    null
                },
                onDragSelection = { sendIntent(CellViewIntent.OnDragSelection(it)) },
                onDragSelectionEnd = { sendIntent(CellViewIntent.OnDragSelectionEnd) },
            )
    }

    menu?.let { menuOptions ->
        NodeActionsBottomSheet(
            menuOptions = menuOptions,
            showViewerOnlyIcon = showViewerOnlyIcon,
            onDismiss = { menu = null },
            onAction = { action ->
                menu = null
                sendIntent(CellViewIntent.OnMenuItemActionSelected(menuOptions.node, action))
            }
        )
    }

    deleteConfirmation?.let { (node, isPermanentDelete) ->
        DeleteConfirmationDialog(
            itemName = node.name ?: "",
            isFolder = node is CellNodeUi.Folder,
            isPermanentDelete = isPermanentDelete,
            isDeleteInProgress = isDeleteInProgress,
            onConfirm = {
                sendIntent(CellViewIntent.OnNodeDeleteConfirmed(node))
            },
            onDismiss = {
                deleteConfirmation = null
            }
        )
    }

    restoreConfirmation?.let {
        RestoreConfirmationDialog(
            itemName = it.name ?: "",
            isFolder = it is CellNodeUi.Folder,
            isRestoreInProgress = isRestoreInProgress,
            onConfirm = {
                sendIntent(CellViewIntent.OnNodeRestoreConfirmed(it))
            },
            onDismiss = {
                restoreConfirmation = null
            }
        )
    }

    showRestoreError?.let {
        UnableToRestoreDialog(
            isFolder = it.isFolder,
            onDismiss = {
                showRestoreError = null
            }
        )
    }

    restoreParentFolderConfirmation?.let {
        RestoreParentFolderConfirmationDialog(
            itemName = it.name ?: "",
            isRestoreInProgress = isRestoreInProgress,
            onConfirm = {
                sendIntent(CellViewIntent.OnParentFolderRestoreConfirmed(it))
            },
            onDismiss = {
                restoreParentFolderConfirmation = null
            }
        )
    }

    editNodeError?.let { error ->
        WireCellErrorDialog(
            title = stringResource(R.string.cell_open_editor_failure_dialog_title),
            message = stringResource(R.string.cell_open_editor_failure_dialog_message),
            onResult = { tryAgain ->
                editNodeError = null
                if (tryAgain) retryEditNodeError(error.nodeUuid, error.readOnly)
            }
        )
    }
    val offlineFileSavedToastDescription = stringResource(R.string.offline_file_saved_message)

    HandleActions(actionsFlow) { action ->
        when (action) {
            is ShowError -> Toast.makeText(context, action.error.message, Toast.LENGTH_SHORT).show()
            is ShowDeleteConfirmation -> deleteConfirmation = action.node to action.isPermanentDelete
            is ShowRestoreConfirmation -> restoreConfirmation = action.node
            is ShowPublicLinkScreen -> showPublicLinkScreen(
                PublicLinkScreenData(
                    assetId = action.cellNode.uuid,
                    fileName = action.cellNode.name ?: action.cellNode.uuid,
                    linkId = action.cellNode.publicLinkId,
                    isFolder = action.cellNode is CellNodeUi.Folder
                )
            )

            is ShowRenameScreen -> showRenameScreen(action.cellNode)
            is ShowMoveToFolderScreen -> showMoveToFolderScreen(action.currentPath, action.nodeToMovePath, action.uuid)
            is ShowBulkMoveToFolderScreen -> showBulkMoveToFolderScreen(action.currentPath, action.nodes)
            is ShowAddRemoveTagsScreen -> showAddRemoveTagsScreen(action.cellNode)
            is ShowVersionHistoryScreen -> showVersionHistoryScreen(action.uuid, action.fileName)
            is ShowDetailsScreen -> showDetailsScreen(action.cellNode)
            is AddToHomeScreen -> if (!DriveShortcuts.pin(context, action.shortcut)) {
                Toast.makeText(context, R.string.add_to_home_screen_not_supported, Toast.LENGTH_SHORT).show()
            }
            is RefreshData -> pagingListItems.refresh()
            is ShowUnableToRestoreDialog -> showRestoreError = action
            is ShowRestoreParentFolderDialog -> restoreParentFolderConfirmation = action.cellNode
            is HideRestoreConfirmation -> restoreConfirmation = null
            is HideRestoreParentFolderDialog -> restoreParentFolderConfirmation = null
            is HideDeleteConfirmation -> deleteConfirmation = null
            is ShowFileDeletedMessage -> showDeleteConfirmation(context, action.isFile, action.permanently)
            is ShowNodesRestoredMessage -> Toast.makeText(
                context,
                context.resources.getQuantityString(R.plurals.cells_bulk_restore_success, action.restoredCount, action.restoredCount),
                Toast.LENGTH_LONG
            ).show()
            is ShowNodesDeletedMessage -> Toast.makeText(
                context,
                context.resources.getQuantityString(
                    if (action.permanently) R.plurals.cells_bulk_permanent_delete_success else R.plurals.cells_bulk_delete_success,
                    action.deletedCount,
                    action.deletedCount
                ),
                Toast.LENGTH_LONG
            ).show()
            is ShowRecycleBinEmptiedMessage -> Toast.makeText(
                context,
                context.resources.getString(R.string.cells_empty_recycle_bin_success),
                Toast.LENGTH_LONG
            ).show()
            is OpenFolder -> openFolder(action.path, action.title, action.parentFolderUuid)
            is ShowEditErrorDialog -> editNodeError = action
            is ShowOfflineFileSaved -> {
                Toast.makeText(
                    context,
                    offlineFileSavedToastDescription,
                    Toast.LENGTH_SHORT
                ).show()
            }
            is ShowOfflineFilesSaved -> Toast.makeText(
                context,
                context.resources.getQuantityString(R.plurals.cells_bulk_offline_success, action.savedCount, action.savedCount),
                Toast.LENGTH_SHORT
            ).show()
            is ShowOfflineAccessRemoved -> Toast.makeText(
                context,
                context.resources.getQuantityString(
                    R.plurals.cells_bulk_remove_offline_success,
                    action.removedCount,
                    action.removedCount
                ),
                Toast.LENGTH_SHORT
            ).show()
            is OpenImageViewer -> showImageViewer(action.file)
            is OpenVideoViewer -> showVideoViewer(action.file)
            is OpenAudioPlayer -> showAudioPlayer(action.file)
            is OpenPdfViewer -> showPdfViewer(action.file)
            is FilesPickedForUpload -> showUploadStatusBottomSheet()
        }
    }

    LaunchedEffect(Unit) {
        fileReadyFlow?.collect { file ->
            val message = fileReadyMessageFormat.format(file.name ?: file.uuid)
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = fileReadyActionLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                sendIntent(CellViewIntent.OnItemClick(file))
            }
        }
    }

    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            menuState.collect { showMenu ->
                menu = showMenu
            }
        }
    }
}

/**
 * Whether the conversation name identifies an item on this screen. It only does on the lists that
 * can span conversations: a conversation's own files list is already scoped to one conversation, so
 * there the items are named by their owner instead. Offline, nodes outside those lists have no
 * conversation data to show.
 */
private fun showsConversationName(
    isOffline: Boolean,
    isAllFiles: Boolean,
    isRecycleBin: Boolean,
    isSearchResult: Boolean,
): Boolean {
    val spansConversations = isAllFiles || isRecycleBin || isSearchResult
    return spansConversations && (!isOffline || isAllFiles || isRecycleBin)
}

@Composable
private fun EmptyScreen(
    modifier: Modifier = Modifier,
    isSearchResult: Boolean = false,
    isAllFiles: Boolean = true,
    isRecycleBin: Boolean = false,
    isOfflineOnly: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(dimensions().spacing16x),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {

        Spacer(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1f)
        )
        val emptyMessage = when {
            isSearchResult -> stringResource(R.string.no_results_found_label)
            isOfflineOnly -> stringResource(R.string.cells_offline_only_empty_title)
            isAllFiles -> stringResource(R.string.file_list_empty_title)
            else -> stringResource(R.string.file_list_empty_title)
        }
        Text(
            text = emptyMessage,
            style = typography().title01,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(dimensions().spacing24x))
        Text(
            text = when {
                isSearchResult -> stringResource(R.string.file_list_search_empty_message)
                isOfflineOnly -> stringResource(R.string.cells_offline_only_empty_message)
                isAllFiles -> stringResource(R.string.file_list_empty_message)
                isRecycleBin -> stringResource(R.string.empty_recycle_bin)
                else -> stringResource(R.string.conversation_file_list_empty_message)
            },
            style = typography().body01,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(dimensions().spacing24x))

        if (!isRecycleBin && !isAllFiles) {
            LearnMoreLink(
                textRes = R.string.empty_screen_learn_more_conversation,
                page = SupportPage.CELLS_CONVERSATION,
            )
        }

        if (isAllFiles && !isOfflineOnly) {
            LearnMoreLink(
                textRes = R.string.empty_screen_learn_more,
                page = SupportPage.CELLS_ALL_FILES,
            )
        }

        Spacer(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1.5f)
        )
    }
}

@Composable
private fun LearnMoreLink(
    @StringRes textRes: Int,
    page: SupportPage,
) {
    val context = LocalContext.current

    val url = supportUrlResource(page)
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.wireTypography.body01,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable {
            CustomTabsHelper.launchUrl(context, url)
        },
    )
}

private fun showDeleteConfirmation(
    context: Context,
    isFile: Boolean,
    isPermanentlyDeleted: Boolean
) {
    val message = when {
        !isFile && isPermanentlyDeleted -> R.string.cells_folder_permanently_deleted_message
        !isFile && !isPermanentlyDeleted -> R.string.cells_folder_deleted_message
        isFile && isPermanentlyDeleted -> R.string.cells_file_permanently_deleted_message
        else -> R.string.cells_file_deleted_message
    }
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}

@MultipleThemePreviews
@Composable
fun PreviewEmptyScreen() {
    WireTheme {
        EmptyScreen(
            isSearchResult = false,
            isAllFiles = true,
        )
    }
}

internal fun LazyPagingItems<*>.isError(): Boolean =
    loadState.refresh is LoadState.Error && itemSnapshotList.isEmpty()

internal fun LazyPagingItems<*>.isLoading(): Boolean =
    loadState.refresh is LoadState.Loading && itemSnapshotList.isEmpty()
