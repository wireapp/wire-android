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
package com.wire.android.ui.home.conversations.attachment

import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wire.android.appLogger
import com.wire.android.media.audiomessage.toNormalizedLoudness
import com.wire.android.ui.common.attachmentdraft.model.AttachmentDraftUi
import com.wire.android.ui.common.attachmentdraft.model.toUiModel
import com.wire.android.ui.home.conversations.ConversationNavArgs
import com.wire.android.ui.home.conversations.MessageSharedState
import com.wire.android.ui.home.conversations.model.AssetBundle
import com.wire.android.ui.home.conversations.usecase.HandleUriAssetUseCase
import com.wire.android.util.ImageQuality
import com.wire.android.ui.sharing.ImportedMediaAsset
import com.wire.android.util.FileManager
import com.wire.android.util.GetMediaMetadataUseCase
import com.wire.android.util.getAudioLengthInMs
import com.wire.kalium.cells.domain.CellUploadEvent
import com.wire.kalium.cells.domain.CellUploadManager
import com.wire.kalium.cells.domain.model.AttachmentDraft
import com.wire.kalium.cells.domain.model.AttachmentUploadStatus
import com.wire.kalium.cells.domain.usecase.AddAttachmentDraftUseCase
import com.wire.kalium.cells.domain.usecase.ObserveAttachmentDraftsUseCase
import com.wire.kalium.cells.domain.usecase.RemoveAttachmentDraftUseCase
import com.wire.kalium.cells.domain.usecase.RetryAttachmentUploadUseCase
import com.wire.kalium.common.functional.onFailure
import com.wire.kalium.common.functional.onSuccess
import com.wire.kalium.logic.data.id.QualifiedID
import com.wire.kalium.logic.data.message.AssetContent
import com.wire.kalium.logic.util.fileExtension
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okio.Path.Companion.toPath
import java.io.File
import com.wire.android.datastore.GlobalDataStore
import com.wire.android.di.metro.WireAssistedViewModelBinding
import com.wire.android.ui.home.conversations.ConversationCoreManualViewModelFactoryGroup

@Suppress("TooManyFunctions", "LongParameterList")
@WireAssistedViewModelBinding(ConversationCoreManualViewModelFactoryGroup::class)
class MessageAttachmentsViewModel @AssistedInject constructor(
    private val handleUriAsset: HandleUriAssetUseCase,
    private val observeAttachments: ObserveAttachmentDraftsUseCase,
    private val addAttachment: AddAttachmentDraftUseCase,
    private val removeAttachment: RemoveAttachmentDraftUseCase,
    private val retryUpload: RetryAttachmentUploadUseCase,
    private val uploadManager: CellUploadManager,
    private val fileManager: FileManager,
    private val globalDataStore: GlobalDataStore,
    private val sharedState: MessageSharedState,
    private val getMediaMetadata: GetMediaMetadataUseCase,
    @Assisted navigationArgs: ConversationNavArgs,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(navigationArgs: ConversationNavArgs): MessageAttachmentsViewModel
    }

    private val conversationNavArgs = navigationArgs
    private val conversationId: QualifiedID = conversationNavArgs.conversationId
    private val uploadObservers = mutableMapOf<String, Job>()
    private val removedAttachments = MutableStateFlow(emptyList<String>())

    val attachments = mutableStateListOf<AttachmentDraftUi>()

    var failedAttachmentDialogState: FailedAttachmentDialogState by mutableStateOf(FailedAttachmentDialogState.Hidden)
        private set

    var incompatibleFileNameDialogState: IncompatibleFileNameDialogState by mutableStateOf(IncompatibleFileNameDialogState.Hidden)
        private set

    var imageQualityDialogState: ImageQualityDialogState by mutableStateOf(ImageQualityDialogState.Hidden)
        private set

    private val pendingIncompatibleBundles: ArrayDeque<AssetBundle> = ArrayDeque()

    init {
        viewModelScope.launch {
            combine(removedAttachments, observeAttachments(conversationId)) { removed, list ->
                list.filterNot { removed.contains(it.uuid) }.mapToUiWithProgress()
            }.collectLatest {
                attachments.clear()
                attachments.addAll(it)
            }
        }

        viewModelScope.launch {
            sharedState.asFlow().collect {
                if (it.isNotEmpty()) {
                    onFilesAddedAsBundle(it)
                }
            }
        }
    }

    fun onAudioRecorded(uri: Uri, wavesMask: List<Int>?) = viewModelScope.launch {
        handleImportedAsset(uri)?.assetBundle?.let { bundle ->
            addAttachment(
                conversationId = conversationId,
                fileName = bundle.fileName,
                assetPath = bundle.dataPath,
                assetSize = bundle.dataSize,
                mimeType = bundle.mimeType,
                assetMetadata = AssetContent.AssetMetadata.Audio(
                    durationMs = getAudioLengthInMs(bundle.dataPath, bundle.mimeType),
                    normalizedLoudness = wavesMask?.toNormalizedLoudness()
                )
            ).onFailure {
                appLogger.e("Failed to add recorded audio attachment: $it", tag = "MessageAttachmentsViewModel")
            }
        }
    }

    fun onFilesSelected(uriList: List<Uri>) {
        viewModelScope.launch {
            if (uriList.any(fileManager::isImage) && globalDataStore.askImageQualityFlow().first()) {
                imageQualityDialogState = ImageQualityDialogState.Visible(uriList)
            } else {
                // the quality saved in the settings applies when the user is not asked
                importFiles(uriList, quality = null)
            }
        }
    }

    fun onImageQualityChosen(quality: ImageQuality) {
        val state = imageQualityDialogState as? ImageQualityDialogState.Visible ?: return
        imageQualityDialogState = ImageQualityDialogState.Hidden
        if (state.isCameraCapture) {
            viewModelScope.launch { importCameraCapture(state.uris.first(), quality) }
        } else {
            importFiles(state.uris, quality)
        }
    }

    fun onImageQualityDialogDismissed() {
        val state = imageQualityDialogState as? ImageQualityDialogState.Visible
        imageQualityDialogState = ImageQualityDialogState.Hidden
        if (state?.isCameraCapture == true) {
            state.uris.forEach(fileManager::deleteCameraCapture)
        }
    }

    private fun importFiles(uriList: List<Uri>, quality: ImageQuality?) = viewModelScope.launch {
        uriList.forEach { uri ->
            handleImportedAsset(uri, quality)?.let { asset ->
                enqueueOrAddAttachment(asset.assetBundle)
            }
        }
    }

    fun onCameraCaptured(uri: Uri) = viewModelScope.launch {
        if (fileManager.isImage(uri) && globalDataStore.askImageQualityFlow().first()) {
            imageQualityDialogState = ImageQualityDialogState.Visible(listOf(uri), isCameraCapture = true)
        } else {
            importCameraCapture(uri, quality = null)
        }
    }

    private suspend fun importCameraCapture(uri: Uri, quality: ImageQuality?) {
        val asset = try {
            handleImportedAsset(uri, quality)
        } finally {
            fileManager.deleteCameraCapture(uri)
        }
        asset?.let { enqueueOrAddAttachment(it.assetBundle) }
    }

    fun onFilesAddedAsBundle(bundles: List<AssetBundle>) = viewModelScope.launch {
        bundles.forEach { bundle ->
            enqueueOrAddAttachment(bundle)
        }
    }

    private fun enqueueOrAddAttachment(bundle: AssetBundle) {
        if (bundle.fileName.hasIncompatibleFileNameCharacters()) {
            pendingIncompatibleBundles.addLast(bundle)
            if (incompatibleFileNameDialogState is IncompatibleFileNameDialogState.Hidden) {
                showNextIncompatibleDialog()
            }
        } else {
            addAttachment(bundle)
        }
    }

    private fun showNextIncompatibleDialog() {
        val next = pendingIncompatibleBundles.firstOrNull() ?: return
        incompatibleFileNameDialogState = IncompatibleFileNameDialogState.Visible(
            sanitizedFileName = next.fileName.sanitizeIncompatibleFileNameCharacters(),
        )
    }

    fun onReplaceFileNameAutomatically() {
        val state = incompatibleFileNameDialogState as? IncompatibleFileNameDialogState.Visible ?: return
        incompatibleFileNameDialogState = IncompatibleFileNameDialogState.Hidden
        pendingIncompatibleBundles.removeFirstOrNull()?.let { bundle ->
            addAttachment(bundle.copy(fileName = state.sanitizedFileName))
        }
        showNextIncompatibleDialog()
    }

    fun onDismissIncompatibleFileNameDialog() {
        incompatibleFileNameDialogState = IncompatibleFileNameDialogState.Hidden
        pendingIncompatibleBundles.removeFirstOrNull()
        showNextIncompatibleDialog()
    }

    private suspend fun handleImportedAsset(uri: Uri, quality: ImageQuality? = null): ImportedMediaAsset? =
        when (val result = handleUriAsset.invoke(uri, saveToDeviceIfInvalid = false, keepOversizedCopy = true, imageQuality = quality)) {
            is HandleUriAssetUseCase.Result.Failure.AssetTooLarge -> ImportedMediaAsset(result.assetBundle, result.maxLimitInMB)
            is HandleUriAssetUseCase.Result.Success -> ImportedMediaAsset(result.assetBundle, null)
            is HandleUriAssetUseCase.Result.Failure.Unknown -> null
        }

    private fun addAttachment(bundle: AssetBundle) = viewModelScope.launch {
        addAttachment(
            conversationId = conversationId,
            fileName = bundle.fileName,
            assetPath = bundle.dataPath,
            assetSize = bundle.dataSize,
            mimeType = bundle.mimeType,
            assetMetadata = getMediaMetadata(bundle.dataPath, bundle.mimeType),
        )
            .onFailure {
                appLogger.e("Failed to add attachment: $it", tag = "MessageAttachmentsViewModel")
            }
    }

    fun onAttachmentMenuClicked(attachment: AttachmentDraftUi) {
        if (attachment.uploadError) {
            failedAttachmentDialogState = FailedAttachmentDialogState.Visible(
                attachment = attachment,
                showRetryOption = File(attachment.localFilePath).exists(),
            )
        } else {
            deleteAttachment(attachment)
        }
    }

    private fun deleteAttachment(attachment: AttachmentDraftUi) = viewModelScope.launch {
        removedAttachments.update { it + attachment.uuid }
        removeAttachment(attachment.uuid)
            .onSuccess {
                removedAttachments.update { it - attachment.uuid }
            }
            .onFailure { error ->
                removedAttachments.update { it - attachment.uuid }
                appLogger.e("Failed to remove attachment: $error", tag = "MessageAttachmentsViewModel")
            }
    }

    private fun getUploadProgress(attachment: AttachmentDraft): Float? =
        when (attachment.uploadStatus) {
            AttachmentUploadStatus.UPLOADED -> null
            AttachmentUploadStatus.FAILED -> 1f
            AttachmentUploadStatus.UPLOADING -> {
                uploadManager.getUploadInfo(attachment.uuid)?.run {
                    observeUpload(attachment.uuid)
                    progress
                }
            }
        }

    private fun observeUpload(uuid: String) {
        uploadObservers[uuid]?.cancel()
        uploadObservers[uuid] = viewModelScope.launch observer@{
            uploadManager.observeUpload(uuid)?.collectLatest { event ->
                when (event) {
                    is CellUploadEvent.UploadProgress -> updateFile(uuid) { copy(uploadProgress = event.progress) }
                    is CellUploadEvent.UploadCancelled -> this@observer.cancel()
                    else -> {}
                }
            }
        }
    }

    private fun updateFile(uuid: String, block: AttachmentDraftUi.() -> AttachmentDraftUi) {
        attachments.indexOfFirst { it.uuid == uuid }.takeIf { it != -1 }?.let { index ->
            attachments[index] = attachments[index].block()
        }
    }

    private fun List<AttachmentDraft>.mapToUiWithProgress(): List<AttachmentDraftUi> =
        map { attachment ->
            attachment.toUiModel().copy(
                uploadProgress = getUploadProgress(attachment),
            )
        }

    fun onAttachmentClicked(attachment: AttachmentDraftUi) {
        if (attachment.uploadError) {
            failedAttachmentDialogState = FailedAttachmentDialogState.Visible(
                attachment = attachment,
                showRetryOption = File(attachment.localFilePath).exists(),
            )
        } else {
            showAttachment(attachment)
        }
    }

    private fun showAttachment(attachment: AttachmentDraftUi) {
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(attachment.fileName.fileExtension() ?: "")
        fileManager.openWithExternalApp(attachment.localFilePath.toPath(), attachment.fileName, mimeType) {
            appLogger.e("Failed to open: ${attachment.localFilePath}", tag = "MessageAttachmentsViewModel")
        }
    }

    fun onFailedAttachmentDialogDismissed() {
        failedAttachmentDialogState = FailedAttachmentDialogState.Hidden
    }

    fun remove() {
        (failedAttachmentDialogState as? FailedAttachmentDialogState.Visible)?.let {
            failedAttachmentDialogState = FailedAttachmentDialogState.Hidden
            deleteAttachment(it.attachment)
        }
    }

    fun retryUpload() {
        (failedAttachmentDialogState as? FailedAttachmentDialogState.Visible)?.let { state ->
            failedAttachmentDialogState = FailedAttachmentDialogState.Hidden
            viewModelScope.launch {
                retryUpload(state.attachment.uuid)
                    .onSuccess {
                        observeUpload(state.attachment.uuid)
                    }
            }
        }
    }
}

sealed interface FailedAttachmentDialogState {
    data object Hidden : FailedAttachmentDialogState
    data class Visible(
        val attachment: AttachmentDraftUi,
        val showRetryOption: Boolean,
    ) : FailedAttachmentDialogState
}

sealed interface ImageQualityDialogState {
    data object Hidden : ImageQualityDialogState
    data class Visible(val uris: List<Uri>, val isCameraCapture: Boolean = false) : ImageQualityDialogState
}

sealed interface IncompatibleFileNameDialogState {
    data object Hidden : IncompatibleFileNameDialogState
    data class Visible(val sanitizedFileName: String) : IncompatibleFileNameDialogState
}

private fun String.hasIncompatibleFileNameCharacters(): Boolean =
    this == "." || startsWith(".") || contains("/") || contains("\\") || contains("\"")

private fun String.sanitizeIncompatibleFileNameCharacters(): String =
    trimStart('.')
        .replace("/", "_")
        .replace("\\", "_")
        .replace("\"", "_")
        .ifEmpty { "file" }
