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
package com.wire.android.navigation.runtime

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.wire.android.appLogger
import com.wire.android.di.metro.WireApplicationGraph
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.session.DoesValidSessionExistResult

/**
 * Shows [content] unless the account has logged out. Recents and old notifications can start an activity for such an
 * account, and opening its session graph would create a session for it.
 */
@Composable
internal fun UnlessLoggedOut(
    userId: UserId,
    appGraph: WireApplicationGraph,
    onLoggedOut: () -> Unit,
    content: @Composable () -> Unit,
) = key(userId) {
    val session by produceState<DoesValidSessionExistResult?>(null) {
        value = appGraph.coreLogic.getGlobalScope().doesValidSessionExist(userId)
    }
    when (val result = session) {
        // Back must not close the app lock screen before it can handle back itself.
        null -> BackHandler {}

        is DoesValidSessionExistResult.Success ->
            if (result.doesValidSessionExist) {
                content()
            } else {
                LaunchedEffect(Unit) {
                    appLogger.w("The account of this activity has logged out")
                    onLoggedOut()
                }
            }

        // Unknown is not logged out: a failed lookup must not close the screen of a running call.
        is DoesValidSessionExistResult.Failure -> content()
    }
}
