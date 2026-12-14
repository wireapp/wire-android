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
package com.wire.android.feature.cells.ui

import com.wire.android.feature.cells.ui.model.CellNodeUi
import com.wire.android.feature.cells.ui.model.NodeBottomSheetAction
import com.wire.android.feature.cells.ui.model.NodeMenuItem
import com.wire.android.feature.cells.ui.model.isEditSupported
import com.wire.android.feature.cells.ui.model.isOfflineDownloadPending
import com.wire.android.feature.cells.ui.model.localFileAvailable
import com.wire.kalium.logic.featureFlags.KaliumConfigs
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Named

@Suppress("CyclomaticComplexMethod", "LongParameterList")
class CellFileActionsMenu @Inject constructor(
    private val featureFlags: KaliumConfigs,
    @Named("offlineFilesEnabled") private val offlineFilesEnabled: Boolean,
    @Named("drivePermissionsEnabled") val drivePermissionsEnabled: Boolean,
    @Named("driveOfflineEnabled") private val driveOfflineEnabled: Boolean,
) {
    /**
     * @param isOfflineOnly whether only the files saved for offline use are listed: the actions changing the node on the
     * server are left out, see [SERVER_ACTIONS].
     */
    internal fun buildMenu(
        cellNode: CellNodeUi,
        isRecycleBin: Boolean,
        isConversationFiles: Boolean,
        isAllFiles: Boolean,
        isSearching: Boolean,
        isCollaboraEnabled: Boolean,
        isOnline: Boolean = true,
        isOfflineOnly: Boolean = false,
    ): List<NodeMenuItem> {
        val menu = buildFullMenu(
            cellNode = cellNode,
            isRecycleBin = isRecycleBin,
            isConversationFiles = isConversationFiles,
            isAllFiles = isAllFiles,
            isSearching = isSearching,
            isCollaboraEnabled = isCollaboraEnabled,
            isOnline = isOnline,
        )
        return if (isOfflineOnly) menu.filterNot { it.action in SERVER_ACTIONS } else menu
    }

    private fun buildFullMenu(
        cellNode: CellNodeUi,
        isRecycleBin: Boolean,
        isConversationFiles: Boolean,
        isAllFiles: Boolean,
        isSearching: Boolean,
        isCollaboraEnabled: Boolean,
        isOnline: Boolean,
    ): List<NodeMenuItem> {
        if (offlineFilesEnabled && !isOnline) {
            return buildList {
                val canOpenOffline = cellNode is CellNodeUi.Folder ||
                        (cellNode is CellNodeUi.File && cellNode.localFileAvailable())
                if (canOpenOffline) {
                    add(NodeMenuItem(NodeBottomSheetAction.OPEN))
                }
                if (driveOfflineEnabled && cellNode is CellNodeUi.File && cellNode.isAvailableOffline) {
                    add(NodeMenuItem(NodeBottomSheetAction.REMOVE_OFFLINE_ACCESS))
                }
            }
        }
        val actions = when {
            isRecycleBin -> recycleBinActions()

            isAllFiles || isSearching -> {
                commonActions(cellNode, isConversationFiles = false)
            }

            isConversationFiles -> {
                val common = commonActions(cellNode, isConversationFiles = true)
                val isTerminal = cellNode is CellNodeUi.File &&
                        (cellNode.isOpenLoading || cellNode.isOfflineDownloadPending())
                if (isTerminal) {
                    common
                } else {
                    common + conversationActions(
                        cellNode = cellNode,
                        isCollaboraEnabled = isCollaboraEnabled,
                    )
                }
            }

            else -> emptyList()
        }

        val showDetails = !isRecycleBin &&
                actions.isNotEmpty() &&
                cellNode is CellNodeUi.File &&
                !cellNode.isOpenLoading &&
                !cellNode.isOfflineDownloadPending()
        return if (showDetails) actions + NodeMenuItem(NodeBottomSheetAction.DETAILS) else actions
    }

    private fun recycleBinActions(): List<NodeMenuItem> = listOf(
        NodeMenuItem(NodeBottomSheetAction.RESTORE),
        NodeMenuItem(NodeBottomSheetAction.DELETE_PERMANENTLY),
    )

    private fun commonActions(
        cellNode: CellNodeUi,
        isConversationFiles: Boolean,
    ): List<NodeMenuItem> = buildList {

        if (cellNode is CellNodeUi.File) {

            when {
                cellNode.isOpenLoading -> {
                    add(NodeMenuItem(NodeBottomSheetAction.CANCEL_LOADING))
                    return@buildList
                }

                cellNode.isOfflineDownloadPending() -> {
                    add(NodeMenuItem(NodeBottomSheetAction.CANCEL_DOWNLOAD))
                    return@buildList
                }

                else -> {

                    add(NodeMenuItem(NodeBottomSheetAction.OPEN))

                    if (cellNode.localFileAvailable()) {
                        addRestrictedForViewerOnly(NodeBottomSheetAction.SHARE, cellNode.isViewerOnly, isConversationFiles)
                    }

                    // "Share via link" is shown alongside "Share" in All files / search.
                    // In conversation files it is provided by conversationActions instead.
                    if (!isConversationFiles) {
                        addRestrictedForViewerOnly(NodeBottomSheetAction.PUBLIC_LINK, cellNode.isViewerOnly, false)
                    }

                    if (offlineFilesEnabled) {
                        when {
                            cellNode.isAvailableOffline && driveOfflineEnabled -> {
                                add(NodeMenuItem(NodeBottomSheetAction.REMOVE_OFFLINE_ACCESS))
                            }

                            !cellNode.isAvailableOffline &&
                                    featureFlags.collaboraIntegration &&
                                    !cellNode.isEditSupported() -> {
                                addRestrictedForViewerOnly(
                                    NodeBottomSheetAction.MAKE_AVAILABLE_OFFLINE,
                                    cellNode.isViewerOnly,
                                    isConversationFiles,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            add(NodeMenuItem(NodeBottomSheetAction.OPEN))
        }
    }

    /**
     * Adds an action that viewer-only (guest) users are not allowed to perform.
     * For viewer-only files it is removed from the bottom sheet in conversation files and shown
     * grayed out (disabled) everywhere else; for regular files it is added normally.
     */
    private fun MutableList<NodeMenuItem>.addRestrictedForViewerOnly(
        action: NodeBottomSheetAction,
        isViewerOnly: Boolean,
        isConversationFiles: Boolean,
    ) {
        val hideAction = isConversationFiles && isViewerOnly && drivePermissionsEnabled
        if (!hideAction) {
            add(NodeMenuItem(action, enabled = !drivePermissionsEnabled || !isViewerOnly))
        }
    }

    private fun conversationActions(
        cellNode: CellNodeUi,
        isCollaboraEnabled: Boolean,
    ): List<NodeMenuItem> = buildList {

        // Viewer-only nodes (files and folders) are read-only: none of the conversation management actions apply.
        if (cellNode.isViewerOnly && drivePermissionsEnabled) return@buildList

        val canEdit = cellNode is CellNodeUi.File &&
                isCollaboraEnabled &&
                featureFlags.collaboraIntegration &&
                cellNode.isEditSupported()

        if (canEdit) {
            add(NodeMenuItem(NodeBottomSheetAction.EDIT))
        }

        if (
            cellNode is CellNodeUi.File &&
            featureFlags.collaboraIntegration &&
            cellNode.isEditSupported()
        ) {
            add(NodeMenuItem(NodeBottomSheetAction.VERSION_HISTORY))
        }

        addAll(
            listOf(
                NodeMenuItem(NodeBottomSheetAction.ADD_REMOVE_TAGS),
                NodeMenuItem(NodeBottomSheetAction.PUBLIC_LINK),
                NodeMenuItem(NodeBottomSheetAction.MOVE),
                NodeMenuItem(NodeBottomSheetAction.RENAME),
                NodeMenuItem(NodeBottomSheetAction.DELETE),
            ),
        )
    }

    private companion object {
        // Delete, rename, move to folder, share via link, add or remove tags.
        val SERVER_ACTIONS = setOf(
            NodeBottomSheetAction.DELETE,
            NodeBottomSheetAction.RENAME,
            NodeBottomSheetAction.MOVE,
            NodeBottomSheetAction.PUBLIC_LINK,
            NodeBottomSheetAction.ADD_REMOVE_TAGS,
        )
    }

    internal sealed interface MenuActionResult
    internal data class Action(val action: CellViewAction) : MenuActionResult
    internal data class Open(val node: CellNodeUi) : MenuActionResult
    internal data class Share(val node: CellNodeUi.File) : MenuActionResult
    internal data class Edit(val node: CellNodeUi) : MenuActionResult
    internal data class CancelLoading(val node: CellNodeUi) : MenuActionResult
    internal data class CancelDownload(val node: CellNodeUi) : MenuActionResult
    internal data class MakeAvailableOffline(val node: CellNodeUi.File) : MenuActionResult
    internal data class RemoveOfflineAccess(val node: CellNodeUi.File) : MenuActionResult

    internal fun onMenuItemAction(
        conversationId: String?,
        parentFolderUuid: String?,
        node: CellNodeUi,
        action: NodeBottomSheetAction,
        onResult: (MenuActionResult) -> Unit,
    ) {
        val result = when (action) {
            NodeBottomSheetAction.OPEN -> Open(node)
            NodeBottomSheetAction.SHARE -> {
                if (node is CellNodeUi.File) {
                    Share(node)
                } else {
                    Action(ShowPublicLinkScreen(node))
                }
            }

            NodeBottomSheetAction.MOVE -> conversationId?.let {
                Action(
                    ShowMoveToFolderScreen(
                        currentPath = it.substringBefore("/"),
                        nodeToMovePath = "$it/${node.name}",
                        uuid = node.uuid
                    )
                )
            } ?: return

            NodeBottomSheetAction.RESTORE -> {
                if (parentFolderUuid != null) {
                    Action(ShowRestoreParentFolderDialog(node))
                } else {
                    Action(ShowRestoreConfirmation(node = node))
                }
            }

            NodeBottomSheetAction.DELETE_PERMANENTLY -> Action(ShowDeleteConfirmation(node = node, isPermanentDelete = true))
            NodeBottomSheetAction.ADD_REMOVE_TAGS -> Action(ShowAddRemoveTagsScreen(node))
            NodeBottomSheetAction.PUBLIC_LINK -> Action(ShowPublicLinkScreen(node))
            NodeBottomSheetAction.RENAME -> Action(ShowRenameScreen(node))
            NodeBottomSheetAction.DELETE -> Action(ShowDeleteConfirmation(node = node, isPermanentDelete = false))
            NodeBottomSheetAction.EDIT -> Edit(node)
            NodeBottomSheetAction.VERSION_HISTORY -> Action(ShowVersionHistoryScreen(node.uuid, node.name ?: ""))
            NodeBottomSheetAction.DETAILS -> Action(ShowDetailsScreen(node))
            // Needs the account the shortcut belongs to, which the view model knows.
            NodeBottomSheetAction.ADD_TO_HOME_SCREEN -> return
            NodeBottomSheetAction.CANCEL_LOADING -> CancelLoading(node)
            NodeBottomSheetAction.CANCEL_DOWNLOAD -> CancelDownload(node)
            NodeBottomSheetAction.MAKE_AVAILABLE_OFFLINE -> {
                if (node is CellNodeUi.File) {
                    MakeAvailableOffline(node)
                } else {
                    Action(ShowPublicLinkScreen(node))
                }
            }

            NodeBottomSheetAction.REMOVE_OFFLINE_ACCESS -> {
                if (node is CellNodeUi.File) {
                    RemoveOfflineAccess(node)
                } else {
                    Action(ShowPublicLinkScreen(node))
                }
            }
        }

        onResult(result)
    }
}
