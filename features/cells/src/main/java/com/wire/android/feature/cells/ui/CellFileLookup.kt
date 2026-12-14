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

import com.wire.android.feature.cells.ui.model.CellNodeUi
import com.wire.android.feature.cells.ui.model.toUiModel
import com.wire.kalium.cells.domain.usecase.GetCellFileUseCase
import com.wire.kalium.cells.domain.usecase.offline.GetOfflineFileUseCase
import com.wire.kalium.common.functional.Either
import dev.zacsweers.metro.Inject

/** Finds a file by its uuid, for when it has to be opened without it being listed first. */
class CellFileLookup @Inject constructor(
    private val getCellFile: GetCellFileUseCase,
    private val getOfflineFile: GetOfflineFileUseCase,
) {

    /** The file from the server, else its offline copy, null when it is neither reachable nor saved offline. */
    internal suspend fun find(uuid: String): CellNodeUi.File? {
        val offlineCopy = getOfflineFile(uuid)
        val node = (getCellFile(uuid) as? Either.Right)?.value
            ?: return offlineCopy?.toCellNodeUi()
        val file = node.toUiModel(isAvailableOffline = offlineCopy != null)
        return file.copy(localPath = file.localPath ?: offlineCopy?.localPath)
    }
}
