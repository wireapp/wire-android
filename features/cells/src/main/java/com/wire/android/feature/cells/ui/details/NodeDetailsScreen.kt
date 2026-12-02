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

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.wire.android.feature.cells.R
import com.wire.android.feature.cells.domain.model.AttachmentFileType
import com.wire.android.feature.cells.domain.model.icon
import com.wire.android.feature.cells.domain.model.previewSupported
import com.wire.android.model.NameBasedAvatar
import com.wire.android.model.UserAvatarData
import com.wire.android.ui.common.avatar.UserProfileAvatar
import com.wire.android.ui.common.colorsScheme
import com.wire.android.ui.common.dimensions
import com.wire.android.ui.common.divider.WireDivider
import com.wire.android.ui.common.preview.MultipleThemePreviews
import com.wire.android.ui.common.scaffold.WireScaffold
import com.wire.android.ui.common.topappbar.NavigationIconType
import com.wire.android.ui.common.topappbar.WireCenterAlignedTopAppBar
import com.wire.android.ui.common.typography
import com.wire.android.ui.home.conversationslist.common.ChannelConversationAvatar
import com.wire.android.ui.home.conversationslist.common.RegularGroupConversationAvatar
import com.wire.android.ui.theme.WireTheme
import com.wire.android.util.FileSizeFormatter
import com.wire.android.util.cellFileDateTime
import kotlin.time.Instant
import com.wire.android.ui.common.R as commonR

@Composable
internal fun NodeDetailsRouteScreen(
    details: NodeDetails,
    viewModel: NodeDetailsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NodeDetailsScreenContent(
        details = details,
        conversation = viewModel.conversation,
        ownerAvatar = viewModel.ownerAvatar,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
    )
}

@Composable
private fun NodeDetailsScreenContent(
    details: NodeDetails,
    conversation: NodeConversation?,
    ownerAvatar: UserAvatarData?,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WireScaffold(
        modifier = modifier,
        topBar = {
            WireCenterAlignedTopAppBar(
                onNavigationPressed = onNavigateBack,
                title = stringResource(R.string.details_top_appbar_title),
                navigationIconType = NavigationIconType.Close(),
                elevation = dimensions().spacing0x,
            )
        },
    ) { innerPadding ->
        NodeDetailsContent(
            details = details,
            conversation = conversation,
            ownerAvatar = ownerAvatar,
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        )
    }
}

@Composable
private fun NodeDetailsContent(
    details: NodeDetails,
    conversation: NodeConversation?,
    ownerAvatar: UserAvatarData?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val formattedSize = details.sizeInBytes?.let { size ->
        remember(size) {
            FileSizeFormatter(context).formatSize(size)
        }
    }
    val formattedModified = details.modifiedTime?.let { time ->
        remember(time) {
            Instant.fromEpochMilliseconds(time).cellFileDateTime()
        }
    }
    val typeLabel = if (details.isFolder) {
        stringResource(R.string.details_type_folder)
    } else {
        details.mimeType?.substringAfter('/')?.uppercase()
    }
    val owner = details.ownerName ?: details.ownerHandle

    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        DetailsHeader(
            details = details,
            subtitle = listOfNotNull(typeLabel, formattedSize).joinToString(" · "),
        )

        WireDivider(modifier = Modifier.fillMaxWidth())

        owner?.let {
            DetailRow(
                label = stringResource(R.string.details_owner_label),
                value = it,
                supportingValue = details.ownerHandle?.takeIf { handle -> handle != it }?.let { handle -> "@$handle" },
                leading = { OwnerAvatar(ownerAvatar, it) },
            )
        }
        details.conversationName?.let {
            DetailRow(
                label = stringResource(R.string.details_conversation_label),
                value = it,
                leading = { ConversationAvatar(conversation, it) },
            )
        }
        details.locationPath()?.let {
            DetailRow(
                label = stringResource(R.string.details_location_label),
                value = it,
                marquee = true,
                leading = { RowIcon(painterResource(R.drawable.ic_folder)) },
            )
        }
        formattedSize?.let {
            DetailRow(
                label = stringResource(R.string.details_size_label),
                value = it,
                leading = { RowIcon(painterResource(commonR.drawable.ic_info)) },
            )
        }
        DetailRow(
            label = stringResource(R.string.details_public_link_label),
            value = stringResource(
                if (details.isSharedPublicly) R.string.details_shared_publicly else R.string.details_not_shared_publicly
            ),
            leading = { RowIcon(painterResource(R.drawable.ic_link)) },
        )
        formattedModified?.let {
            DetailRow(
                label = stringResource(R.string.details_modified_label),
                value = it,
                leading = { RowIcon(painterResource(commonR.drawable.ic_calendar)) },
            )
        }
        details.tags.takeIf { it.isNotEmpty() }?.let {
            DetailRow(
                label = stringResource(R.string.details_tags_label),
                value = it.joinToString(", "),
                marquee = true,
                leading = { RowIcon(painterResource(R.drawable.ic_tags)) },
            )
        }
    }
}

@Composable
private fun DetailsHeader(
    details: NodeDetails,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(dimensions().spacing16x),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DetailsPreview(details)
        Text(
            modifier = Modifier
                .padding(top = dimensions().spacing16x)
                .basicMarquee(iterations = Int.MAX_VALUE),
            text = details.name.orEmpty(),
            style = typography().title01,
            color = colorsScheme().onSurface,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
        if (subtitle.isNotEmpty()) {
            Text(
                modifier = Modifier.padding(top = dimensions().spacing4x),
                text = subtitle,
                style = typography().label04,
                color = colorsScheme().secondaryText,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DetailsPreview(details: NodeDetails) {
    val shape = RoundedCornerShape(dimensions().spacing12x)
    val assetType = details.mimeType?.let { AttachmentFileType.fromMimeType(it) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(dimensions().spacing200x)
            .clip(shape)
            .background(colorsScheme().surfaceVariant)
            .border(dimensions().spacing1x, colorsScheme().outline, shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            details.previewUrl != null && assetType?.previewSupported() == true -> {
                val request = ImageRequest.Builder(LocalContext.current)
                    .diskCacheKey(details.contentHash)
                    .memoryCacheKey(details.contentHash)
                    .data(details.previewUrl)
                    .crossfade(true)
                    .build()
                AsyncImage(
                    modifier = Modifier.fillMaxSize(),
                    model = request,
                    contentScale = ContentScale.Fit,
                    contentDescription = null,
                )
            }

            else -> Image(
                modifier = Modifier.size(dimensions().spacing72x),
                painter = painterResource(if (details.isFolder || assetType == null) R.drawable.ic_folder_item else assetType.icon()),
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingValue: String? = null,
    marquee: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dimensions().spacing16x, vertical = dimensions().spacing12x),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensions().spacing16x),
        ) {
            Box(modifier = Modifier.size(dimensions().spacing40x), contentAlignment = Alignment.Center) { leading() }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = typography().label04,
                    color = colorsScheme().secondaryText,
                )
                Text(
                    modifier = if (marquee) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier,
                    text = value,
                    style = typography().body01,
                    color = colorsScheme().onSurface,
                    maxLines = if (marquee) 1 else Int.MAX_VALUE,
                    softWrap = !marquee,
                )
                supportingValue?.let {
                    Text(
                        text = it,
                        style = typography().label04,
                        color = colorsScheme().secondaryText,
                        maxLines = 1,
                    )
                }
            }
        }
        WireDivider(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun OwnerAvatar(avatar: UserAvatarData?, name: String) {
    InitialsAvatar(name, avatar?.takeIf { it.asset != null })
}

@Composable
private fun InitialsAvatar(name: String, avatar: UserAvatarData? = null) {
    UserProfileAvatar(
        avatarData = avatar ?: UserAvatarData(nameBasedAvatar = NameBasedAvatar(fullName = name, accentColor = -1)),
        size = dimensions().spacing40x,
        padding = dimensions().spacing0x,
    )
}

@Composable
private fun ConversationAvatar(conversation: NodeConversation?, name: String) {
    val size = dimensions().spacing40x
    val padding = dimensions().spacing0x
    when (conversation) {
        is NodeConversation.Channel -> ChannelConversationAvatar(
            conversationId = conversation.id,
            isPrivateChannel = conversation.isPrivate,
            size = size,
            padding = padding,
        )

        is NodeConversation.Group -> RegularGroupConversationAvatar(
            conversationId = conversation.id,
            size = size,
            padding = padding,
        )

        null -> InitialsAvatar(name)
    }
}

@Composable
private fun RowIcon(painter: androidx.compose.ui.graphics.painter.Painter) {
    Icon(
        modifier = Modifier.size(dimensions().spacing24x),
        painter = painter,
        contentDescription = null,
        tint = colorsScheme().secondaryText,
    )
}

@MultipleThemePreviews
@Composable
private fun PreviewNodeDetailsRouteScreen() {
    WireTheme {
        NodeDetailsScreenContent(
            conversation = null,
            ownerAvatar = null,
            details = NodeDetails(
                name = "A very long file name that does not fit on the screen of a phone.pdf",
                remotePath = "conversationId/Projects/2026/A very long file name that does not fit on the screen of a phone.pdf",
                sizeInBytes = 2_342_342,
                ownerName = "Test User",
                ownerHandle = "testuser",
                ownerUserId = null,
                conversationName = "Test Conversation",
                conversationId = null,
                modifiedTime = 1_700_000_000_000,
                mimeType = "application/pdf",
                previewUrl = null,
                contentHash = null,
                isSharedPublicly = true,
                isFolder = false,
                tags = listOf("work", "important"),
            ),
            onNavigateBack = {},
        )
    }
}
