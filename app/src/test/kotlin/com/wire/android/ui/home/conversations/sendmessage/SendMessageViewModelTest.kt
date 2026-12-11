/*
 * Wire
 * Copyright (C) 2024 Wire Swiss GmbH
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

package com.wire.android.ui.home.conversations.sendmessage

import android.location.Location
import androidx.core.net.toUri
import app.cash.turbine.test
import com.wire.android.config.CoroutineTestExtension
import com.wire.android.feature.analytics.model.AnalyticsEvent
import com.wire.android.ui.home.conversations.AssetTooLargeDialogState
import com.wire.android.ui.home.conversations.ConversationSnackbarMessages
import com.wire.android.ui.home.conversations.SureAboutMessagingDialogState
import com.wire.android.ui.home.conversations.model.AssetBundle
import com.wire.android.ui.home.conversations.model.UriAsset
import com.wire.android.ui.home.conversations.usecase.HandleUriAssetUseCase
import com.wire.android.ui.home.messagecomposer.model.ComposableMessageBundle
import com.wire.android.ui.home.messagecomposer.model.Ping
import com.wire.kalium.common.error.NetworkFailure
import com.wire.kalium.logic.data.asset.AttachmentType
import com.wire.kalium.logic.data.conversation.Conversation
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.message.linkpreview.MessageLinkPreview
import com.wire.kalium.logic.failure.LegalHoldEnabledForConversationFailure
import com.wire.kalium.logic.feature.asset.upload.AssetUploadParams
import com.wire.kalium.logic.feature.asset.upload.ScheduleNewAssetMessageResult
import com.wire.kalium.logic.feature.message.linkpreview.LinkPreviewTarget
import com.wire.kalium.network.api.model.GenericAPIErrorResponse
import com.wire.kalium.network.exceptions.KaliumException
import io.mockk.coVerify
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.Path.Companion.toPath
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(CoroutineTestExtension::class)
@Suppress("LargeClass")
class SendMessageViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `given same composer url when updating link preview twice then it is fetched only once`() = runTest {
        val preview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 0,
            title = "Wire"
        )
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withGeneratedLinkPreviewResult(preview)
            .arrange()

        viewModel.updateLinkPreview("https://wire.com", emptyList())
        advanceUntilIdle()
        viewModel.updateLinkPreview("hello https://wire.com", emptyList())
        advanceUntilIdle()

        assertEquals(6, viewModel.currentLinkPreview?.urlOffset)
        coVerify(exactly = 1) {
            arrangement.generateLinkPreview(any(), any())
        }
    }

    @Test
    fun `given composer url changes when new preview fetch fails then cached preview is removed`() = runTest {
        val initialPreview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 0,
            title = "Wire"
        )
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .arrange()

        io.mockk.coEvery {
            arrangement.generateLinkPreview("https://wire.com", any())
        } returns initialPreview
        io.mockk.coEvery {
            arrangement.generateLinkPreview("https://example.com", any())
        } returns null

        viewModel.updateLinkPreview("https://wire.com", emptyList())
        advanceUntilIdle()
        assertEquals("https://wire.com", viewModel.currentLinkPreview?.url)

        viewModel.updateLinkPreview("https://example.com", emptyList())
        advanceUntilIdle()

        assertEquals(null, viewModel.currentLinkPreview)
    }

    @Test
    fun `given prefetched composer preview when sending same text then cached preview is reused`() = runTest {
        val preview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 0,
            title = "Wire"
        )
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withGeneratedLinkPreviewResult(preview)
            .withSuccessfulSendTextMessage()
            .withDetectedLinkPreviewTarget(LinkPreviewTarget("https://wire.com", 0))
            .arrange()

        viewModel.updateLinkPreview("https://wire.com", emptyList())
        advanceUntilIdle()

        viewModel.trySendMessage(
            ComposableMessageBundle.SendTextMessageBundle(
                conversationId = conversationId,
                message = "https://wire.com",
                mentions = emptyList(),
            )
        )
        advanceUntilIdle()

        coVerify(exactly = 1) {
            arrangement.generateLinkPreview(any(), any())
        }
        coVerify(exactly = 1) {
            arrangement.sendTextMessage(
                conversationId = conversationId,
                text = "https://wire.com",
                linkPreviews = listOf(preview),
                mentions = emptyList(),
                quotedMessageId = null
            )
        }
    }

    @Test
    fun `given prefetched preview snapshot when live preview state is cleared then sending reuses snapshot`() = runTest {
        val preview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 0,
            title = "Wire"
        )
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withSuccessfulSendTextMessage()
            .withDetectedLinkPreviewTarget(LinkPreviewTarget("https://wire.com", 0))
            .arrange()

        viewModel.clearLinkPreview()

        viewModel.trySendMessage(
            ComposableMessageBundle.SendTextMessageBundle(
                conversationId = conversationId,
                message = "https://wire.com",
                mentions = emptyList(),
                prefetchedLinkPreview = preview,
            )
        )
        advanceUntilIdle()

        coVerify(exactly = 0) {
            arrangement.generateLinkPreview(any(), any())
        }
        coVerify {
            arrangement.sendTextMessage(
                conversationId = conversationId,
                text = "https://wire.com",
                linkPreviews = listOf(preview),
                mentions = emptyList(),
                quotedMessageId = null
            )
        }
    }

    @Test
    fun `given standalone link with preview when sending then raw link remains in outgoing text`() = runTest {
        val preview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 1,
            title = "Wire"
        )
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withGeneratedLinkPreviewResult(preview)
            .withSuccessfulSendTextMessage()
            .withDetectedLinkPreviewTarget(LinkPreviewTarget("https://wire.com", 1))
            .arrange()

        viewModel.updateLinkPreview(" https://wire.com ", emptyList())
        advanceUntilIdle()

        viewModel.trySendMessage(
            ComposableMessageBundle.SendTextMessageBundle(
                conversationId = conversationId,
                message = " https://wire.com ",
                mentions = emptyList(),
            )
        )
        advanceUntilIdle()

        coVerify {
            arrangement.sendTextMessage(
                conversationId = conversationId,
                text = " https://wire.com ",
                linkPreviews = listOf(preview),
                mentions = emptyList(),
                quotedMessageId = null
            )
        }
    }

    @Test
    fun `given link with surrounding text when sending then raw link remains in outgoing text`() = runTest {
        val preview = MessageLinkPreview(
            url = "https://wire.com",
            urlOffset = 6,
            title = "Wire"
        )
        val message = "hello https://wire.com world"
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withGeneratedLinkPreviewResult(preview)
            .withSuccessfulSendTextMessage()
            .withDetectedLinkPreviewTarget(LinkPreviewTarget("https://wire.com", 6))
            .arrange()

        viewModel.updateLinkPreview(message, emptyList())
        advanceUntilIdle()

        viewModel.trySendMessage(
            ComposableMessageBundle.SendTextMessageBundle(
                conversationId = conversationId,
                message = message,
                mentions = emptyList(),
            )
        )
        advanceUntilIdle()

        coVerify {
            arrangement.sendTextMessage(
                conversationId = conversationId,
                text = message,
                linkPreviews = listOf(preview),
                mentions = emptyList(),
                quotedMessageId = null
            )
        }
    }

    @Test
    fun `given the user sends an asset message, when invoked, then sendAssetMessageUseCase gets called`() =
        runTest {
            // Given
            val mockedAttachment = AssetBundle(
                "key",
                "file/x-zip",
                "Mocked-data-path".toPath(),
                1L,
                "mocked_file.zip",
                AttachmentType.GENERIC_FILE
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .arrange()

            // When
            viewModel.sendAttachment(mockedAttachment, conversationId)

            advanceUntilIdle()
            // Then
            coVerify(exactly = 1) {
                arrangement.sendAssetMessage.invoke(any())
            }

            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.File
                    }
                )
            }
        }

    @Test
    fun `given the user sends an image message, when invoked, then sendAssetMessageUseCase gets called`() =
        runTest {
            // Given
            val assetPath = "mocked-asset-data-path".toPath()
            val assetContent = "some-dummy-image".toByteArray()
            val assetName = "mocked_image.jpeg"
            val assetSize = 1L
            val mockedAttachment = AssetBundle(
                "key",
                "image/jpeg",
                assetPath,
                assetSize,
                assetName,
                AttachmentType.IMAGE
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withStoredAsset(assetPath, assetContent)
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .arrange()

            // When
            viewModel.sendAttachment(mockedAttachment, conversationId)

            advanceUntilIdle()
            // Then
            coVerify(exactly = 1) {
                arrangement.sendAssetMessage.invoke(any())
            }

            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Photo
                    }
                )
            }
        }

    @Test
    fun `given unreadable image dimensions, shows an error without scheduling the send`() = runTest {
        val attachment = AssetBundle("key", "image/jpeg", "invalid.jpg".toPath(), 1L, "invalid.jpg", AttachmentType.IMAGE)
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit(imageDimensions = null)
            .withStoredAsset(attachment.dataPath, byteArrayOf(0))
            .arrange()

        viewModel.infoMessage.test {
            viewModel.sendAttachment(attachment, conversationId)

            assertEquals(ConversationSnackbarMessages.ErrorSendingImage, awaitItem())
            coVerify(exactly = 0) { arrangement.sendAssetMessage(any()) }
        }
    }

    @Test
    fun `given the user picks a null attachment, when invoking sendAttachmentMessage, no use case gets called`() =
        runTest {
            // Given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .arrange()
            val mockedAttachment = null

            // When
            viewModel.sendAttachment(mockedAttachment, conversationId)

            advanceUntilIdle()
            coVerify(inverse = true) {
                arrangement.sendAssetMessage.invoke(any())
            }

            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given a user picks an too large image asset, when invoked, then sendAssetMessageUseCase isn't called`() =
        runTest {
            // Given
            val limit = 25
            val mockedAttachment = AssetBundle(
                "key",
                "image/jpeg",
                "some-data-path".toPath(),
                limit + 1L,
                "mocked_image.jpeg",
                AttachmentType.IMAGE
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.AssetTooLarge(mockedAttachment, 25))
                .arrange()
            val mockedMessageBundle = ComposableMessageBundle.UriPickedBundle(
                conversationId = conversationId,
                attachmentUri = UriAsset("mocked_image.jpeg".toUri(), false)
            )

            // When
            viewModel.trySendMessage(mockedMessageBundle)

            advanceUntilIdle()
            // Then
            coVerify(inverse = true) {
                arrangement.sendAssetMessage.invoke(any())
            }
            assert(viewModel.assetTooLargeDialogState is AssetTooLargeDialogState.Visible)
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that a free user picks an asset larger than 25MB, when invoked, then sendAssetMessageUseCase isn't called`() =
        runTest {
            // Given
            val limit = 25
            val mockedAttachment = AssetBundle(
                "key",
                "file/x-zip",
                "some-data-path".toPath(),
                limit + 1L,
                "mocked_asset.zip",
                AttachmentType.GENERIC_FILE
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.AssetTooLarge(mockedAttachment, limit))
                .arrange()
            val mockedMessageBundle = ComposableMessageBundle.UriPickedBundle(
                conversationId = conversationId,
                attachmentUri = UriAsset("mocked_image.jpeg".toUri(), false)
            )

            // When
            viewModel.trySendMessage(mockedMessageBundle)

            advanceUntilIdle()
            // Then
            coVerify(inverse = true) {
                arrangement.sendAssetMessage.invoke(any())
            }
            assert(viewModel.assetTooLargeDialogState is AssetTooLargeDialogState.Visible)
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given attachment picked and error when handling asset from uri, then show message to user`() =
        runTest {
            // Given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.Unknown)
                .arrange()
            val mockedMessageBundle = ComposableMessageBundle.UriPickedBundle(
                conversationId = conversationId,
                attachmentUri = UriAsset("mocked_image.jpeg".toUri(), false)
            )

            // When
            viewModel.infoMessage.test {
                viewModel.trySendMessage(mockedMessageBundle)

                advanceUntilIdle()
                // Then
                coVerify(inverse = true) {
                    arrangement.sendAssetMessage.invoke(any())
                }
                assertEquals(ConversationSnackbarMessages.ErrorPickingAttachment, awaitItem())
                verify(exactly = 0) {
                    arrangement.analyticsManager.sendEvent(any())
                }
            }
        }

    @Test
    fun `given a camera capture is handled successfully, when sending, then the capture file is deleted`() =
        runTest {
            val mockedAttachment = AssetBundle(
                "key",
                "image/jpeg",
                "some-data-path".toPath(),
                1L,
                "image_attachment.jpg",
                AttachmentType.IMAGE
            )
            val captureUri = "image_attachment.jpg".toUri()
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .arrange()

            viewModel.trySendMessage(
                ComposableMessageBundle.UriPickedBundle(conversationId, UriAsset(captureUri, isCameraCapture = true))
            )
            advanceUntilIdle()

            verify(exactly = 1) { arrangement.fileManager.deleteCameraCapture(captureUri) }
        }

    @Test
    fun `given a camera capture is too large, when sending, then the capture file is deleted`() =
        runTest {
            val mockedAttachment = AssetBundle(
                "key",
                "video/mp4",
                "some-data-path".toPath(),
                26L,
                "video_attachment.mp4",
                AttachmentType.VIDEO
            )
            val captureUri = "video_attachment.mp4".toUri()
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.AssetTooLarge(mockedAttachment, 25))
                .arrange()

            viewModel.trySendMessage(
                ComposableMessageBundle.UriPickedBundle(conversationId, UriAsset(captureUri, isCameraCapture = true))
            )
            advanceUntilIdle()

            verify(exactly = 1) { arrangement.fileManager.deleteCameraCapture(captureUri) }
        }

    @Test
    fun `given handling a camera capture is cancelled, when sending, then the capture file is still deleted`() =
        runTest {
            val captureUri = "image_attachment.jpg".toUri()
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withHandleUriAssetCancelled()
                .arrange()

            viewModel.trySendMessage(
                ComposableMessageBundle.UriPickedBundle(conversationId, UriAsset(captureUri, isCameraCapture = true))
            )
            advanceUntilIdle()

            verify(exactly = 1) { arrangement.fileManager.deleteCameraCapture(captureUri) }
        }

    @Test
    fun `given a camera capture fails to be handled, when sending, then the capture file is deleted`() =
        runTest {
            val captureUri = "image_attachment.jpg".toUri()
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.Unknown)
                .arrange()

            viewModel.trySendMessage(
                ComposableMessageBundle.UriPickedBundle(conversationId, UriAsset(captureUri, isCameraCapture = true))
            )
            advanceUntilIdle()

            verify(exactly = 1) { arrangement.fileManager.deleteCameraCapture(captureUri) }
        }

    @Test
    fun `given a picked file that is not a camera capture, when sending, then the file is not deleted`() =
        runTest {
            val mockedAttachment = AssetBundle(
                "key",
                "image/jpeg",
                "some-data-path".toPath(),
                1L,
                "picked.jpg",
                AttachmentType.IMAGE
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .arrange()

            viewModel.trySendMessage(
                ComposableMessageBundle.UriPickedBundle(conversationId, UriAsset("picked.jpg".toUri()))
            )
            advanceUntilIdle()

            verify(exactly = 0) { arrangement.fileManager.deleteCameraCapture(any()) }
        }

    @Test
    fun `given that a user sends an ping message, when invoked, then sendKnockUseCase and pingRinger are called`() =
        runTest {
            // Given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .arrange()

            // When
            viewModel.trySendMessage(
                messageBundle = Ping(conversationId)
            )

            advanceUntilIdle()
            // Then
            coVerify(exactly = 1) { arrangement.sendKnockUseCase.invoke(any(), any()) }
            verify(exactly = 1) { arrangement.pingRinger.ping(any(), isReceivingPing = false) }
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Ping
                    }
                )
            }
        }

    @Test
    fun `given the user sends an audio message, when invoked, then sendAssetMessageUseCase gets called`() =
        runTest {
            // Given
            val assetPath = "mocked-asset-data-path".toPath()
            val assetContent = "some-dummy-audio".toByteArray()
            val assetName = "mocked_audio.m4a"
            val assetSize = 1L
            val mockedAttachment = AssetBundle(
                "key",
                "audio/mp4",
                assetPath,
                assetSize,
                assetName,
                AttachmentType.AUDIO
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withStoredAsset(assetPath, assetContent)
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id"))
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .arrange()

            // When
            viewModel.sendAttachment(mockedAttachment, conversationId)

            advanceUntilIdle()
            // Then
            coVerify(exactly = 1) {
                arrangement.sendAssetMessage.invoke(any())
            }
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Audio
                    }
                )
            }
        }

    @Test
    fun `given that user sends a text message, when invoked, then send typing stopped event and remove draft are called`() = runTest {
        // given
        val (arrangement, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withSuccessfulSendTextMessage()
            .arrange()

        // when
        viewModel.trySendMessage(ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList()))
        advanceUntilIdle()
        // then
        coVerify(exactly = 1) {
            arrangement.sendTextMessage.invoke(
                any(),
                any(),
                any(),
                any()
            )
        }
        coVerify(exactly = 1) {
            arrangement.sendTypingEvent.invoke(
                any(),
                eq(Conversation.TypingIndicatorMode.STOPPED)
            )
        }
        coVerify(exactly = 1) {
            arrangement.removeMessageDraftUseCase.invoke(any())
        }
        verify(exactly = 1) {
            arrangement.analyticsManager.sendEvent(
                match {
                    it is AnalyticsEvent.Contributed.Text
                }
            )
        }
    }

    @Test
    fun `given that user sends an edited text message, when invoked, then send typing stopped event and remove draft are called`() =
        runTest {
            // given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSuccessfulSendEditTextMessage()
                .arrange()

            // when
            viewModel.trySendMessage(
                ComposableMessageBundle.EditMessageBundle(
                    conversationId,
                    "mocked-text-message",
                    "new-mocked-text-message",
                    emptyList()
                )
            )
            advanceUntilIdle()
            // then
            coVerify(exactly = 1) {
                arrangement.sendEditTextMessage.invoke(
                    any(),
                    any(),
                    any(),
                    any(),
                    any()
                )
            }
            coVerify(exactly = 1) {
                arrangement.sendTypingEvent.invoke(
                    any(),
                    eq(Conversation.TypingIndicatorMode.STOPPED)
                )
            }
            coVerify(exactly = 1) {
                arrangement.removeMessageDraftUseCase.invoke(any())
            }
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Text
                    }
                )
            }
        }

    @Test
    fun `given that user sends an edited multipart message, when invoked, then send typing stopped event and send multipart use case is called`() =
        runTest {
            // given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSuccessfulSendEditMultipartMessage()
                .arrange()

            // when
            viewModel.trySendMessage(
                ComposableMessageBundle.EditMultipartMessageBundle(
                    conversationId,
                    "mocked-text-message",
                    "new-mocked-text-message",
                    emptyList()
                )
            )
            advanceUntilIdle()
            // then
            coVerify(exactly = 1) {
                arrangement.sendEditMultipartMessage.invoke(
                    any(),
                    any(),
                    any(),
                    any(),
                    any()
                )
            }
            coVerify(exactly = 1) {
                arrangement.sendTypingEvent.invoke(
                    any(),
                    eq(Conversation.TypingIndicatorMode.STOPPED)
                )
            }
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Text
                    }
                )
            }
        }

    @Test
    fun `given conversation not found on text send then show Leave guidance once`() = runTest {
        val error = KaliumException.InvalidRequestError(GenericAPIErrorResponse(404, "Conversation not found", "no-conversation"))
        val (_, viewModel) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withFailedSendTextMessage(NetworkFailure.ServerMiscommunication(error))
            .arrange()

        viewModel.infoMessage.test {
            viewModel.trySendMessage(ComposableMessageBundle.SendTextMessageBundle(conversationId, "text", emptyList()))
            advanceUntilIdle()

            assertEquals(ConversationSnackbarMessages.ConversationUnavailableOnSend, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `given other client errors on text send then do not show Leave guidance`() = runTest {
        val responses = listOf(
            GenericAPIErrorResponse(404, "Member not found", "no-conversation-member"),
            GenericAPIErrorResponse(403, "Forbidden", "no-conversation"),
        )
        for (response in responses) {
            val (_, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withFailedSendTextMessage(NetworkFailure.ServerMiscommunication(KaliumException.InvalidRequestError(response)))
                .arrange()

            viewModel.infoMessage.test {
                viewModel.trySendMessage(ComposableMessageBundle.SendTextMessageBundle(conversationId, "text", emptyList()))
                advanceUntilIdle()
                expectNoEvents()
            }
        }
    }

    @Test
    fun `given that user need to be informed about verification, when invoked sending, then message is not sent and dialog shown`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withInformAboutVerificationBeforeMessagingFlag(false)
                .arrange()

            // when
            viewModel.trySendMessage(messageBundle)
            advanceUntilIdle()
            // then
            coVerify(exactly = 0) {
                arrangement.sendTextMessage.invoke(
                    any(),
                    any(),
                    any(),
                    any()
                )
            }
            assertEquals(
                SureAboutMessagingDialogState.Visible.ConversationVerificationDegraded(conversationId, listOf(messageBundle)),
                viewModel.sureAboutMessagingDialogState
            )
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that user needs to be informed about enabled legal hold when sending, then message is not sent and dialog shown`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withObserveConversationUnderLegalHoldNotified(false)
                .arrange()
            // when
            viewModel.trySendMessage(messageBundle)
            advanceUntilIdle()
            // then
            coVerify(exactly = 0) { arrangement.sendTextMessage.invoke(any(), any(), any(), any()) }
            assertEquals(
                SureAboutMessagingDialogState.Visible.ConversationUnderLegalHold.BeforeSending(conversationId, listOf(messageBundle)),
                viewModel.sureAboutMessagingDialogState
            )
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that user chose to dismiss when enabled legal hold before sending, then message is not sent and dialog hidden`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withObserveConversationUnderLegalHoldNotified(false)
                .arrange()
            viewModel.trySendMessage(messageBundle)
            // when
            advanceUntilIdle()
            arrangement.withObserveConversationUnderLegalHoldNotified(true)
            viewModel.dismissSureAboutSendingMessage()
            advanceUntilIdle()
            // then
            coVerify(exactly = 0) { arrangement.sendTextMessage.invoke(any(), any(), any(), any()) }
            assertEquals(SureAboutMessagingDialogState.Hidden, viewModel.sureAboutMessagingDialogState)
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that user chose to send anyway when enabled legal hold before sending, then message is sent and dialog hidden`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withObserveConversationUnderLegalHoldNotified(false)
                .withSuccessfulSendTextMessage()
                .arrange()
            viewModel.trySendMessage(messageBundle)
            // when
            arrangement.withObserveConversationUnderLegalHoldNotified(true)
            viewModel.acceptSureAboutSendingMessage()
            advanceUntilIdle()
            // then
            coVerify(exactly = 1) { arrangement.sendTextMessage.invoke(any(), any(), any(), any()) }
            assertEquals(SureAboutMessagingDialogState.Hidden, viewModel.sureAboutMessagingDialogState)
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Text
                    }
                )
            }
        }

    @Test
    fun `given that user needs to be informed about enabled legal hold when sending fails, then message is not resent and dialog shown`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val messageId = "messageId"
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withFailedSendTextMessage(LegalHoldEnabledForConversationFailure(messageId))
                .arrange()
            // when
            viewModel.trySendMessage(messageBundle)
            advanceUntilIdle()
            // then
            coVerify(exactly = 0) { arrangement.retryFailedMessageUseCase.invoke(eq(messageId), any()) }
            assertEquals(
                SureAboutMessagingDialogState.Visible.ConversationUnderLegalHold.AfterSending(conversationId, listOf(messageId)),
                viewModel.sureAboutMessagingDialogState
            )
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that user chose to dismiss when enabled legal hold when sending fails, then message is not resent and dialog hidden`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val messageId = "messageId"
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withObserveConversationUnderLegalHoldNotified(true)
                .withFailedSendTextMessage(LegalHoldEnabledForConversationFailure(messageId))
                .arrange()
            viewModel.trySendMessage(messageBundle)
            advanceUntilIdle()
            // when
            viewModel.dismissSureAboutSendingMessage()
            advanceUntilIdle()
            // then
            coVerify(exactly = 0) { arrangement.retryFailedMessageUseCase.invoke(any(), any()) }
            assertEquals(SureAboutMessagingDialogState.Hidden, viewModel.sureAboutMessagingDialogState)
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(any())
            }
        }

    @Test
    fun `given that user chose to send anyway when enabled legal hold when sending fails, then message is resent and dialog hidden`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.SendTextMessageBundle(conversationId, "mocked-text-message", emptyList())
            val messageId = "messageId"
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withFailedSendTextMessage(LegalHoldEnabledForConversationFailure(messageId))
                .withSuccessfulRetryFailedMessage()
                .arrange()
            viewModel.trySendMessage(messageBundle)
            advanceUntilIdle()
            // when
            viewModel.acceptSureAboutSendingMessage()
            advanceUntilIdle()
            // then
            coVerify(exactly = 1) { arrangement.retryFailedMessageUseCase.invoke(eq(messageId), any()) }
            assertEquals(SureAboutMessagingDialogState.Hidden, viewModel.sureAboutMessagingDialogState)
            verify(exactly = 0) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Text
                    }
                )
            }
        }

    @Test
    fun `given that user sends a location message and valid, then message is sent to use case`() =
        runTest {
            // given
            val messageBundle = ComposableMessageBundle.LocationBundle(
                conversationId,
                "mocked-location-message",
                Location("mocked-provider")
            )
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSuccessfulSendLocationMessage()
                .arrange()
            viewModel.trySendMessage(messageBundle)

            // when
            advanceUntilIdle()
            // then
            coVerify(exactly = 1) { arrangement.sendLocation.invoke(any(), any(), any(), any(), any()) }
            assertEquals(SureAboutMessagingDialogState.Hidden, viewModel.sureAboutMessagingDialogState)
            verify(exactly = 1) {
                arrangement.analyticsManager.sendEvent(
                    match {
                        it is AnalyticsEvent.Contributed.Location
                    }
                )
            }
        }

    @Test
    fun `given mimeType is DisabledByTeam, when trying to send, then show message to user`() =
        runTest {
            // Given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Failure.DisabledByTeam)
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Failure.Unknown)
                .arrange()

            val mockedAttachment = AssetBundle(
                "key",
                "application/pdf",
                "some-data-path".toPath(),
                1L,
                "mocked_file.pdf",
                AttachmentType.GENERIC_FILE
            )

            // When
            viewModel.infoMessage.test {
                viewModel.sendAttachment(mockedAttachment, conversationId)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) {
                    arrangement.sendAssetMessage.invoke(any())
                }
                assertEquals(ConversationSnackbarMessages.ErrorAssetRestriction, awaitItem())
                verify(exactly = 0) {
                    arrangement.analyticsManager.sendEvent(any())
                }
            }
        }

    @Test
    fun `given mimeType is RestrictedFileType, when trying to send, then show message to user`() =
        runTest {
            val assetPath = "mocked-asset-data-path".toPath()
            val assetContent = "some-dummy-audio".toByteArray()

            val mockedAttachment = AssetBundle(
                "key",
                "application/pdf",
                "some-data-path".toPath(),
                1L,
                "mocked_file.pdf",
                AttachmentType.GENERIC_FILE
            )

            // Given
            val (arrangement, viewModel) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withStoredAsset(assetPath, assetContent)
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(mockedAttachment))
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Failure.RestrictedFileType)
                .arrange()

            // When
            viewModel.infoMessage.test {
                viewModel.sendAttachment(mockedAttachment, conversationId)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) {
                    arrangement.sendAssetMessage.invoke(any())
                }
                assertEquals(ConversationSnackbarMessages.ErrorAssetRestriction, awaitItem())
                verify(exactly = 0) {
                    arrangement.analyticsManager.sendEvent(any())
                }
            }
        }

    @Test
    fun `given text is being shared, when initializing the viewmodel, then message is sent to use the case`() = runTest {
        val textToShare = "my nice text to share"
        val (arrangement, _) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withPendingTextBundle(textToShare)
            .withSuccessfulSendTextMessage()
            .arrange()
        advanceUntilIdle()

        coVerify { arrangement.sendTextMessage(any(), eq(textToShare), any(), any()) }
        verify(exactly = 1) {
            arrangement.analyticsManager.sendEvent(
                match {
                    it is AnalyticsEvent.Contributed.Text
                }
            )
        }
    }

    @Test
    fun `given an asset is being shared and Cells is not enabled, when initializing the viewmodel, then message is sent to use the case`() =
        runTest {
            val assetBundles = arrayOf(
                AssetBundle(
                    "key1",
                    "application/pdf",
                    "some-data-path1".toPath(),
                    1L,
                    "mocked_file1.pdf",
                    AttachmentType.GENERIC_FILE
                ),
                AssetBundle(
                    "key2",
                    "application/pdf",
                    "some-data-path2".toPath(),
                    1L,
                    "mocked_file2.pdf",
                    AttachmentType.GENERIC_FILE
                )
            )
            val (arrangement, _) = SendMessageViewModelArrangement()
                .withSuccessfulViewModelInit()
                .withPendingAssetBundle(*assetBundles)
                .withCellsEnabledForConversation(false)
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id1"))
                .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id2"))
                .arrange()
            advanceUntilIdle()

            assetBundles.forEach { bundle ->
                coVerify {
                    arrangement.sendAssetMessage(
                        AssetUploadParams(
                            conversationId = conversationId,
                            assetDataPath = bundle.dataPath,
                            assetDataSize = bundle.dataSize,
                            assetName = bundle.fileName,
                            assetMimeType = bundle.mimeType,
                            assetWidth = null,
                            assetHeight = null,
                            audioLengthInMs = 0L,
                            audioNormalizedLoudness = null
                        )
                    )
                }
                verify {
                    arrangement.analyticsManager.sendEvent(any())
                }
            }
        }

    @Test
    fun `given an asset is being shared and Cells is enabled, when initializing the viewmodel, then emit the message`() = runTest {
        val assetBundles = arrayOf(
            AssetBundle(
                "key1",
                "application/pdf",
                "some-data-path1".toPath(),
                1L,
                "mocked_file1.pdf",
                AttachmentType.GENERIC_FILE
            ),
            AssetBundle(
                "key2",
                "application/pdf",
                "some-data-path2".toPath(),
                1L,
                "mocked_file2.pdf",
                AttachmentType.GENERIC_FILE
            )
        )
        val (arrangement, _) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withPendingAssetBundle(*assetBundles)
            .withCellsEnabledForConversation(true)
            .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id1"))
            .withSendAttachmentMessageResult(ScheduleNewAssetMessageResult.Success("some-message-id2"))
            .arrange()

        advanceUntilIdle()

        coVerify(exactly = 1) {
            arrangement.sharedState.postBundles(any())
        }
    }

    @Test
    fun givenDriveIsOffboarded_whenPendingBundlesArrive_thenNothingIsSentOrPosted() = runTest {
        val assetBundle = AssetBundle(
            key = "key",
            mimeType = "text/plain",
            dataPath = "some-data-path".toPath(),
            dataSize = 1L,
            fileName = "file.txt",
            assetType = AttachmentType.GENERIC_FILE
        )
        val (arrangement, _) = SendMessageViewModelArrangement()
            .withSuccessfulViewModelInit()
            .withPendingAssetBundle(assetBundle)
            .withDriveOffboarded()
            .withCellsEnabledForConversation(true)
            .arrange()
        advanceUntilIdle()

        coVerify(exactly = 0) { arrangement.sharedState.postBundles(any()) }
        coVerify(exactly = 0) { arrangement.sendAssetMessage(any()) }
    }

    companion object {
        val conversationId: ConversationId = ConversationId("some-dummy-value", "some.dummy.domain")
    }
}
