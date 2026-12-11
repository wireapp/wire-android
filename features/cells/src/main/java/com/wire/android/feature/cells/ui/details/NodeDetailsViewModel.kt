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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wire.android.model.ImageAsset
import com.wire.android.model.UserAvatarData
import com.wire.kalium.logic.data.conversation.ConversationDetails
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.id.QualifiedIdMapper
import com.wire.kalium.logic.feature.conversation.ObserveConversationDetailsUseCase
import com.wire.kalium.logic.feature.user.GetUserInfoResult
import com.wire.kalium.logic.feature.user.ObserveUserInfoUseCase
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.launch

/** The kind of conversation a node lives in, which decides the avatar it is shown with. */
internal sealed interface NodeConversation {
    val id: ConversationId

    data class Group(override val id: ConversationId) : NodeConversation
    data class Channel(override val id: ConversationId, val isPrivate: Boolean) : NodeConversation
}

class NodeDetailsViewModel @AssistedInject constructor(
    @Assisted private val navArgs: NodeDetailsNavArgs,
    private val observeConversationDetails: ObserveConversationDetailsUseCase,
    private val observeUserInfo: ObserveUserInfoUseCase,
    private val qualifiedIdMapper: QualifiedIdMapper,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(navArgs: NodeDetailsNavArgs): NodeDetailsViewModel
    }

    internal var conversation by mutableStateOf<NodeConversation?>(null)
        private set

    internal var ownerAvatar by mutableStateOf<UserAvatarData?>(null)
        private set

    init {
        navArgs.ownerUserId?.takeIf { it.isNotBlank() }?.let { rawId ->
            viewModelScope.launch {
                observeUserInfo(qualifiedIdMapper.fromStringToQualifiedID(rawId)).collect { result ->
                    ownerAvatar = (result as? GetUserInfoResult.Success)?.otherUser?.let { user ->
                        UserAvatarData(
                            asset = (user.completePicture ?: user.previewPicture)?.let { ImageAsset.UserAvatarAsset(it) },
                            availabilityStatus = user.availabilityStatus,
                        )
                    }
                }
            }
        }
        navArgs.conversationId?.let { rawId ->
            val conversationId = qualifiedIdMapper.fromStringToQualifiedID(rawId)
            viewModelScope.launch {
                observeConversationDetails(conversationId).collect { result ->
                    conversation = (result as? ObserveConversationDetailsUseCase.Result.Success)
                        ?.conversationDetails
                        ?.let { details ->
                            when (details) {
                                is ConversationDetails.Group.Channel ->
                                    NodeConversation.Channel(
                                        conversationId,
                                        details.access == ConversationDetails.Group.Channel.ChannelAccess.PRIVATE
                                    )

                                is ConversationDetails.Group -> NodeConversation.Group(conversationId)
                                else -> null
                            }
                        }
                }
            }
        }
    }
}
