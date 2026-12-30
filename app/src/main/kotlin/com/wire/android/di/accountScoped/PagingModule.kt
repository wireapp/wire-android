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
package com.wire.android.di.accountScoped

import com.wire.kalium.cells.CellsScope
import com.wire.kalium.cells.domain.usecase.GetPaginatedCellConversationsFlowUseCase
import com.wire.kalium.cells.domain.usecase.GetPaginatedFilesFlowUseCase
import com.wire.kalium.cells.paginatedConversationsFlowUseCase
import com.wire.kalium.cells.paginatedFilesFlowUseCase
import com.wire.kalium.logic.feature.asset.GetPaginatedFlowOfAssetMessageByConversationIdUseCase
import com.wire.kalium.logic.feature.asset.ObservePaginatedAssetImageMessages
import com.wire.kalium.logic.feature.conversation.ConversationScope
import com.wire.kalium.logic.feature.conversation.GetPaginatedFlowOfConversationDetailsWithEventsBySearchQueryUseCase
import com.wire.kalium.logic.feature.conversation.GetPaginatedFlowOfConversationDetailsWithMembersBySearchQueryUseCase
import com.wire.kalium.logic.feature.conversation.getPaginatedFlowOfConversationDetailsWithEventsBySearchQuery
import com.wire.kalium.logic.feature.conversation.getPaginatedFlowOfConversationDetailsWithMembersBySearchQuery
import com.wire.kalium.logic.feature.message.GetPaginatedFlowOfMessagesByConversationUseCase
import com.wire.kalium.logic.feature.message.GetPaginatedFlowOfMessagesBySearchQueryAndConversationIdUseCase
import com.wire.kalium.logic.feature.message.MessageScope
import com.wire.kalium.logic.feature.message.getPaginatedFlowOfAssetMessageByConversationId
import com.wire.kalium.logic.feature.message.getPaginatedFlowOfMessagesByConversation
import com.wire.kalium.logic.feature.message.getPaginatedFlowOfMessagesBySearchQueryAndConversation
import com.wire.kalium.logic.feature.message.observePaginatedImageAssetMessageByConversationId
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides

/** Kalium declares its Android paging use cases as extension properties, which the graph cannot see through an included scope. */
@BindingContainer
object PagingModule {

    @Provides
    fun provideMessages(messages: MessageScope): GetPaginatedFlowOfMessagesByConversationUseCase =
        messages.getPaginatedFlowOfMessagesByConversation

    @Provides
    fun provideMessageSearch(messages: MessageScope): GetPaginatedFlowOfMessagesBySearchQueryAndConversationIdUseCase =
        messages.getPaginatedFlowOfMessagesBySearchQueryAndConversation

    @Provides
    fun provideAssetMessages(messages: MessageScope): GetPaginatedFlowOfAssetMessageByConversationIdUseCase =
        messages.getPaginatedFlowOfAssetMessageByConversationId

    @Provides
    fun provideImageMessages(messages: MessageScope): ObservePaginatedAssetImageMessages =
        messages.observePaginatedImageAssetMessageByConversationId

    @Provides
    fun provideConversationsWithEvents(
        conversations: ConversationScope
    ): GetPaginatedFlowOfConversationDetailsWithEventsBySearchQueryUseCase =
        conversations.getPaginatedFlowOfConversationDetailsWithEventsBySearchQuery

    @Provides
    fun provideConversationsWithMembers(
        conversations: ConversationScope
    ): GetPaginatedFlowOfConversationDetailsWithMembersBySearchQueryUseCase =
        conversations.getPaginatedFlowOfConversationDetailsWithMembersBySearchQuery

    @Provides
    fun provideCellFiles(cells: CellsScope): GetPaginatedFilesFlowUseCase = cells.paginatedFilesFlowUseCase

    @Provides
    fun provideCellConversations(cells: CellsScope): GetPaginatedCellConversationsFlowUseCase = cells.paginatedConversationsFlowUseCase
}
