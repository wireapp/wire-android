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

package com.wire.android.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.wire.android.appLogger
import com.wire.android.di.ApplicationContext
import com.wire.android.ui.home.conversations.model.AssetBundle
import com.wire.android.util.dispatchers.DefaultDispatcherProvider
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.data.asset.AttachmentType
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okio.Path
import okio.Path.Companion.toPath
import java.io.File
import java.io.IOException
import java.util.UUID

@SingleIn(AppScope::class)
@Suppress("TooManyFunctions")
class FileManager @Inject constructor(@ApplicationContext private val context: Context) {
    /**
     * Saves the asset to the public Downloads folder.
     * MediaStore can reject the insert (e.g. IllegalStateException from MediaProvider), so failures are reported via [onError].
     */
    @Suppress("TooGenericExceptionCaught", "LongParameterList")
    suspend fun saveToExternalStorage(
        assetName: String,
        assetDataPath: Path,
        assetDataSize: Long,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider(),
        onError: suspend () -> Unit,
        onFileSaved: suspend (String?) -> Unit
    ): Unit = withContext(dispatcher.io()) {
        val savedFileUri = try {
            saveFileToDownloadsFolder(assetName, assetDataPath, assetDataSize, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = if (e is DownloadsSaveException) "${e::class.simpleName}: ${e.message}" else e::class.simpleName
            appLogger.e("There was an error while saving the file to the Downloads folder: $detail")
            onError()
            return@withContext
        }
        onFileSaved(context.getFileName(savedFileUri))
    }

    suspend fun saveToExternalMediaStorage(
        assetName: String,
        assetDataPath: Path,
        assetDataSize: Long,
        assetMimeType: String,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider()
    ): String? = withContext(dispatcher.io()) {
        saveFileDataToMediaFolder(assetName, assetDataPath, assetDataSize, assetMimeType, context)?.let {
            context.getFileName(it)
        }
    }

    fun openWithExternalApp(assetDataPath: Path, assetName: String?, onError: () -> Unit) {
        openAssetFileWithExternalApp(assetDataPath, context, assetName, null, onError)
    }

    fun openWithExternalApp(assetDataPath: Path, assetName: String, mimeType: String?, onError: () -> Unit) {
        openAssetFileWithExternalApp(assetDataPath, context, assetName, mimeType, onError)
    }

    fun shareWithExternalApp(assetDataPath: Path, assetName: String?, onError: () -> Unit) {
        shareAssetFileWithExternalApp(assetDataPath, context, assetName, onError)
    }

    fun localFileExists(localPath: String): Boolean = localPath.isNotBlank() && File(localPath).exists()

    suspend fun copyToPath(uri: Uri, path: Path, dispatcher: DispatcherProvider = DefaultDispatcherProvider()): Long =
        withContext(dispatcher.io()) {
            val file = path.toFile()
            var size: Long
            file.setWritable(true)
            context.contentResolver.openInputStream(uri).use { inputStream ->
                file.outputStream().use {
                    size = inputStream?.copyTo(it) ?: -1L
                }
            }
            return@withContext size
        }

    suspend fun copyToUri(
        sourcePath: Path,
        destinationUri: Uri,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider(),
    ) =
        withContext(dispatcher.io()) {
            context.contentResolver.copyFile(destinationUri, sourcePath)
        }

    suspend fun getTempWritableVideoUri(
        tempCachePath: Path,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider(),
    ): Uri = withContext(dispatcher.io()) {
        val tempVideoPath = "$tempCachePath/$TEMP_VIDEO_ATTACHMENT_FILENAME".toPath()
        return@withContext getTempWritableAttachmentUri(context, tempVideoPath)
    }

    suspend fun getTempWritableImageUri(
        tempCachePath: Path,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider(),
    ): Uri = withContext(dispatcher.io()) {
        val tempImagePath = "$tempCachePath/$TEMP_IMG_ATTACHMENT_FILENAME".toPath()
        return@withContext getTempWritableAttachmentUri(context, tempImagePath)
    }

    fun deleteCameraCapture(uri: Uri) {
        context.deleteFileProviderSharedCacheFile(uri)
    }

    // TODO we should handle those errors more user friendly
    @Suppress("TooGenericExceptionCaught", "LongParameterList")
    suspend fun getAssetBundleFromUri(
        attachmentUri: Uri,
        assetDestinationPath: Path,
        specifiedMimeType: String? = null, // specify a particular mimetype, otherwise it will be taken from the uri / file extension
        audioWavesMask: List<Int>? = null,
        imageQuality: ImageQuality = ImageQuality.REDUCED,
        dispatcher: DispatcherProvider = DefaultDispatcherProvider(),
    ): AssetBundle? = withContext(dispatcher.io()) {
        try {
            // validate if the uri has a valid schema
            checkValidSchema(attachmentUri)
            val assetKey = UUID.randomUUID().toString()
            val assetFileName = context.getFileName(attachmentUri)
                ?: throw IOException("The selected asset has an invalid name")
            val mimeType = specifiedMimeType ?: attachmentUri
                .getMimeType(context)
                .orDefault(DEFAULT_FILE_MIME_TYPE)
            val attachmentType = AttachmentType.fromMimeTypeString(mimeType)
            val assetSize = if (attachmentType == AttachmentType.IMAGE && imageQuality == ImageQuality.REDUCED) {
                attachmentUri.resampleImageAndCopyToTempPath(context, assetDestinationPath)
            } else {
                // Original quality images are copied untouched, like any other file.
                // TODO: We should add also a video resampling logic soon, that way we could drastically reduce as well the number
                //  of video assets hitting the max limit.
                copyToPath(attachmentUri, assetDestinationPath)
            }
            AssetBundle(assetKey, mimeType, assetDestinationPath, assetSize, assetFileName, attachmentType, audioWavesMask)
        } catch (e: IOException) {
            appLogger.e("There was an error while obtaining the file from disk: ${e::class.simpleName}")
            null
        } catch (e: Exception) {
            appLogger.e("There was an error while handling file from disk: ${e::class.simpleName}")
            null
        }
    }

    fun isImage(uri: Uri): Boolean =
        AttachmentType.fromMimeTypeString(uri.getMimeType(context).orDefault(DEFAULT_FILE_MIME_TYPE)) == AttachmentType.IMAGE

    fun openUrlWithExternalApp(url: String, mimeType: String, onError: () -> Unit) {
        openAssetUrlWithExternalApp(url, mimeType, context, onError)
    }

    /**
     * Validates that the given [Uri] uses a supported scheme for importing an asset.
     *
     * If an unsupported scheme is found, an [IllegalArgumentException] is thrown.
     */
    fun checkValidSchema(uri: Uri) {
        appLogger.d("Validating Uri scheme: ${uri.scheme}")
        require(ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) {
            "Only content URIs are supported"
        }
    }

    companion object {
        private const val TEMP_IMG_ATTACHMENT_FILENAME = "image_attachment.jpg"
        private const val TEMP_VIDEO_ATTACHMENT_FILENAME = "video_attachment.mp4"
    }
}
