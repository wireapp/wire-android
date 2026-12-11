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
package com.wire.android.feature.cells.ui.details

import com.wire.android.feature.cells.ui.model.CellNodeUi
import kotlinx.serialization.Serializable

/** Snapshot of the information about a file or folder shown on the details screen. */
@Serializable
data class NodeDetails(
    val name: String?,
    val remotePath: String?,
    val sizeInBytes: Long?,
    val ownerName: String?,
    val ownerHandle: String?,
    val ownerUserId: String?,
    val conversationName: String?,
    val conversationId: String?,
    val modifiedTime: Long?,
    val mimeType: String?,
    val previewUrl: String?,
    val contentHash: String?,
    val isSharedPublicly: Boolean,
    val isFolder: Boolean,
    val tags: List<String>,
)

fun CellNodeUi.toNodeDetails() = NodeDetails(
    name = name,
    remotePath = remotePath,
    sizeInBytes = size,
    ownerName = userName,
    ownerHandle = userHandle,
    ownerUserId = ownerUserId,
    conversationName = conversationName,
    conversationId = (this as? CellNodeUi.File)?.conversationId,
    modifiedTime = modifiedTime,
    mimeType = (this as? CellNodeUi.File)?.mimeType,
    previewUrl = (this as? CellNodeUi.File)?.previewUrl,
    contentHash = (this as? CellNodeUi.File)?.contentHash,
    isSharedPublicly = publicLinkId != null,
    isFolder = this is CellNodeUi.Folder,
    tags = tags,
)

/**
 * The folder the node lives in, or null when its path is not known. The first segment of a remote
 * path is the conversation the node belongs to, so it is shown by the conversation name, or left
 * out when that is not known.
 */
internal fun NodeDetails.locationPath(): String? {
    val parents = remotePath
        ?.split('/')
        ?.filter { it.isNotEmpty() }
        ?.dropLast(1)
        ?: return null
    val segments = listOfNotNull(conversationName) + parents.drop(1)
    return "/" + segments.joinToString("/")
}
