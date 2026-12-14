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

package com.wire.android.feature.cells.ui.shortcut

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.wire.android.di.CurrentAccount
import com.wire.android.feature.cells.ui.model.CellNodeUi
import com.wire.kalium.logic.data.user.UserId
import dev.zacsweers.metro.Inject

/** A home screen shortcut opening a file, or the content of a folder, of the Drive. */
data class DriveShortcut(val id: String, val label: String, val link: Uri)

/**
 * Builds the [DriveShortcut] of a node, and pins it to the home screen. Its link is handled by the app's deep link
 * processor, with [PARAM_USER] to open it in the account it was created in.
 */
class DriveShortcuts @Inject constructor(
    @CurrentAccount private val currentAccount: UserId,
) {

    /** Null when the node has no known path to be opened again from. */
    fun shortcutFor(node: CellNodeUi): DriveShortcut? {
        val remotePath = node.remotePath?.takeIf { it.isNotBlank() } ?: return null
        val rootConversationId = remotePath.substringBefore("/")
        val builder = Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST)
            .appendPath(rootConversationId)
            .appendQueryParameter(PARAM_USER, currentAccount.toString())
        node.conversationName?.let { builder.appendQueryParameter(PARAM_CONVERSATION_NAME, it) }

        when (node) {
            is CellNodeUi.Folder -> builder
                .appendQueryParameter(PARAM_PATH, remotePath)
                .appendQueryParameter(PARAM_TITLE, node.name ?: remotePath.substringAfterLast("/"))

            // A file opens from the folder holding it.
            is CellNodeUi.File -> {
                if (!remotePath.contains("/")) return null
                val folderPath = remotePath.substringBeforeLast("/")
                builder
                    .appendQueryParameter(PARAM_PATH, folderPath)
                    .appendQueryParameter(PARAM_TITLE, folderPath.substringAfterLast("/"))
                    .appendQueryParameter(PARAM_FILE, node.uuid)
            }
        }

        return DriveShortcut(
            id = "$ID_PREFIX${currentAccount}_${node.uuid}",
            label = node.name ?: remotePath.substringAfterLast("/"),
            link = builder.build(),
        )
    }

    companion object {
        /** Asks the launcher to pin [shortcut], which the user still has to confirm. False when it can't be asked. */
        fun pin(context: Context, shortcut: DriveShortcut): Boolean {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return false
            launchIntent.action = Intent.ACTION_VIEW
            launchIntent.data = shortcut.link

            val info = ShortcutInfoCompat.Builder(context, shortcut.id)
                .setShortLabel(shortcut.label)
                .setLongLabel(shortcut.label)
                .setIcon(IconCompat.createWithResource(context, context.applicationInfo.icon))
                .setIntent(launchIntent)
                .build()
            return ShortcutManagerCompat.requestPinShortcut(context, info, null)
        }

        const val SCHEME = "wire"
        const val HOST = "drive-files"
        const val PARAM_USER = "user-to-use"

        /** Path of the folder to open, starting with its conversation id. */
        const val PARAM_PATH = "path"
        const val PARAM_TITLE = "title"

        /** Name of the conversation the folder belongs to, the first of its breadcrumbs. */
        const val PARAM_CONVERSATION_NAME = "conversation-name"

        /** UUID of the file to open from the folder at [PARAM_PATH]. */
        const val PARAM_FILE = "file"
        private const val ID_PREFIX = "drive_"
    }
}
