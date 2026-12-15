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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NodeDetailsTest {

    @Test
    fun `GIVEN nested file AND conversation name WHEN computing location THEN conversation replaces the root segment`() {
        val details = details(remotePath = "convId/Projects/2026/file.pdf", conversationName = "Team")

        assertEquals("/Team/Projects/2026", details.locationPath())
    }

    @Test
    fun `GIVEN file at the root AND no conversation name WHEN computing location THEN it is the root`() {
        val details = details(remotePath = "convId/file.pdf", conversationName = null)

        assertEquals("/", details.locationPath())
    }

    @Test
    fun `GIVEN unknown remote path WHEN computing location THEN there is no location`() {
        assertNull(details(remotePath = null, conversationName = "Team").locationPath())
    }

    private fun details(remotePath: String?, conversationName: String?) = NodeDetails(
        name = "file.pdf",
        remotePath = remotePath,
        sizeInBytes = null,
        ownerName = null,
        ownerHandle = null,
        ownerUserId = null,
        conversationName = conversationName,
        conversationId = null,
        modifiedTime = null,
        mimeType = null,
        previewUrl = null,
        contentHash = null,
        isSharedPublicly = false,
        isFolder = false,
        tags = emptyList(),
    )
}
