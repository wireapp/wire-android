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

@file:Suppress("TooManyFunctions")

package com.wire.android.util

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Environment.DIRECTORY_DOWNLOADS
import android.os.Parcelable
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns.DATA
import android.provider.MediaStore.MediaColumns.DISPLAY_NAME
import android.provider.MediaStore.MediaColumns.MIME_TYPE
import android.provider.MediaStore.MediaColumns.SIZE
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import com.wire.android.R
import com.wire.android.appLogger
import com.wire.android.util.ImageUtil.ImageSizeClass
import com.wire.android.util.ImageUtil.ImageSizeClass.Medium
import com.wire.android.util.dispatchers.DefaultDispatcherProvider
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.kalium.logic.data.asset.isAudioMimeType
import com.wire.kalium.logic.util.buildFileName
import com.wire.kalium.logic.util.fileExtension
import com.wire.kalium.logic.util.splitFileExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

@Suppress("MagicNumber")
suspend fun Uri.toByteArray(context: Context, dispatcher: DispatcherProvider = DefaultDispatcherProvider()): ByteArray {
    return withContext(dispatcher.io()) {
        context.contentResolver.openInputStream(this@toByteArray)?.use { it.readBytes() } ?: ByteArray(16)
    }
}

fun getTempWritableAttachmentUri(context: Context, attachmentPath: Path): Uri {
    val file = context.fileProviderSharedCacheFile(attachmentPath.name)
    file.setWritable(true)
    return context.fileProviderUri(file)
}

suspend fun createPemFile(
    pathname: String,
    content: String
): File {
    return withContext(Dispatchers.IO) {
        return@withContext File(
            Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            ),
            pathname
        ).apply {
            writeText(content)
        }
    }
}

private fun Context.saveFileDataToDownloadsFolder(assetName: String, downloadedDataPath: Path, fileSize: Long): Uri {
    val sourceFile = downloadedDataPath.toFile()
    val cachedBytes = Files.size(sourceFile.toPath())
    if (fileSize > 0L && cachedBytes == 0L) {
        throw DownloadsSaveException(
            "Attachment cache is empty before saving to Downloads (expectedBytes=$fileSize, cachedBytes=$cachedBytes)"
        )
    }

    val resolver = contentResolver
    val mimeType = Uri.parse(downloadedDataPath.toString()).getMimeType(this@saveFileDataToDownloadsFolder)
    val downloadsDir = Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS)
    // we need to find the next available name with copy counter by ourselves before copying
    // MediaStore appends the extension derived from the MIME type, so check uniqueness against the same name
    val desiredAssetName = assetName.ifEmpty { ATTACHMENT_FILENAME }.withExtensionFromMimeType(mimeType)
    val availableAssetName = findFirstUniqueName(downloadsDir, desiredAssetName)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val contentValues = ContentValues().apply {
            put(DISPLAY_NAME, availableAssetName)
            put(MIME_TYPE, mimeType)
            put(SIZE, fileSize)
        }
        val insertedUri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
        } catch (e: IllegalStateException) {
            // MediaStore throws e.g. "Failed to build unique file" when it can't find a free name for the file,
            // so retry once with a name that can't be taken
            appLogger.w("Inserting the file into Downloads failed, retrying with a unique name: ${e::class.simpleName}")
            contentValues.put(DISPLAY_NAME, availableAssetName.withTimestampSuffix(System.currentTimeMillis()))
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
        }
        val downloadedUri = insertedUri ?: throw DownloadsSaveException("Could not create an entry in Downloads")
        downloadedUri.also {
            resolver.copyFileToDownloads(it, sourceFile, fileSize, cachedBytes)
        }
    } else {
        val authority = getProviderAuthority()
        val destinationFile = File(downloadsDir, availableAssetName)
        val downloadManager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        FileProvider.getUriForFile(this, authority, destinationFile).also { downloadedUri ->
            resolver.copyFileToDownloads(downloadedUri, sourceFile, fileSize, cachedBytes)
            downloadManager.addCompletedDownload(
                /* title = */
                availableAssetName,
                /* description = */
                availableAssetName,
                /* isMediaScannerScannable = */
                true,
                /* mimeType = */
                mimeType.orEmpty().ifEmpty { "*/*" },
                /* path = */
                destinationFile.absolutePath,
                /* length = */
                fileSize,
                /* showNotification = */
                false
            )
        }
    }
}

/**
 * Appends the extension matching [mimeType] when the name has none, e.g. "image" + "image/jpeg" -> "image.jpg".
 * MediaStore does the same on insert, so without it the uniqueness check runs against a different name.
 */
@VisibleForTesting
internal fun String.withExtensionFromMimeType(mimeType: String?): String {
    if (fileExtension() != null) return this
    val extension = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
    return if (extension.isNullOrEmpty()) this else "$this.$extension"
}

/**
 * Adds a timestamp before the extension, e.g. "image.jpg" -> "image_1700000000000.jpg".
 */
@VisibleForTesting
internal fun String.withTimestampSuffix(timestamp: Long): String {
    val (name, extension) = splitFileExtension()
    return buildFileName("${name}_$timestamp", extension)
}

fun ContentResolver.copyFile(destinationUri: Uri, sourcePath: Path) {
    copyFileBytes(destinationUri, sourcePath.toFile())
}

private fun ContentResolver.copyFileBytes(destinationUri: Uri, sourceFile: File): Long? =
    openOutputStream(destinationUri)?.use { output ->
        sourceFile.inputStream().use { input -> input.copyTo(output) }.also { output.flush() }
    }

@Suppress("TooGenericExceptionCaught")
private fun ContentResolver.copyFileToDownloads(destinationUri: Uri, sourceFile: File, expectedBytes: Long, cachedBytes: Long) {
    try {
        val copiedBytes = copyFileBytes(destinationUri, sourceFile)
            ?: throw DownloadsSaveException("Could not open Downloads for writing (expectedBytes=$expectedBytes, cachedBytes=$cachedBytes)")
        if (expectedBytes > 0L || cachedBytes > 0L) {
            verifyDownload(destinationUri, expectedBytes, cachedBytes, copiedBytes)
        }
    } catch (e: Exception) {
        runCatching { delete(destinationUri, null, null) }.exceptionOrNull()?.let(e::addSuppressed)
        throw e
    }
}

private fun ContentResolver.verifyDownload(destinationUri: Uri, expectedBytes: Long, cachedBytes: Long, copiedBytes: Long) {
    // Read the saved file after closing the output. MediaStore's size column can reflect the supplied metadata.
    val firstByte = if (copiedBytes == 0L) {
        -1
    } else {
        openInputStream(destinationUri)?.use { it.read() }
            ?: throw DownloadsSaveException(
                "Could not verify the attachment in Downloads (cachedBytes=$cachedBytes, copiedBytes=$copiedBytes)"
            )
    }
    if (firstByte == -1) {
        throw DownloadsSaveException(
            "Attachment became empty while saving to Downloads " +
                "(expectedBytes=$expectedBytes, cachedBytes=$cachedBytes, copiedBytes=$copiedBytes)"
        )
    }
}

private fun Context.saveFileDataToMediaFolder(assetName: String, downloadedDataPath: Path, fileSize: Long, mimeType: String): Uri? {
    val normalizedFileName = assetName.normalizeFileName()

    val resolver = contentResolver
    val directory = Environment.getExternalStoragePublicDirectory(
        when {
            isVideoFile(mimeType) -> Environment.DIRECTORY_MOVIES
            isImageFile(mimeType) -> Environment.DIRECTORY_PICTURES
            isAudioFile(mimeType) -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_DOCUMENTS
        }
    )
    directory.mkdirs()
    val contentValues = ContentValues().apply {
        val availableAssetName = findFirstUniqueName(directory, normalizedFileName.ifEmpty { ATTACHMENT_FILENAME })
        put(DISPLAY_NAME, availableAssetName)
        put(MIME_TYPE, mimeType)
        put(SIZE, fileSize)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            put(DATA, "$directory/$availableAssetName")
        }
    }
    val volume = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) MediaStore.VOLUME_EXTERNAL else MediaStore.VOLUME_EXTERNAL_PRIMARY
    val externalContentUri = when {
        isVideoFile(mimeType) -> MediaStore.Video.Media.getContentUri(volume)
        isImageFile(mimeType) -> MediaStore.Images.Media.getContentUri(volume)
        isAudioFile(mimeType) -> MediaStore.Audio.Media.getContentUri(volume)
        else -> MediaStore.Files.getContentUri(volume)
    }
    val insertedUri = resolver.insert(externalContentUri, contentValues) ?: run {
        val authority = getProviderAuthority()
        // we need to find the next available name with copy counter by ourselves before copying
        val availableAssetName = findFirstUniqueName(directory, normalizedFileName.ifEmpty { ATTACHMENT_FILENAME })
        val destinationFile = File(directory, availableAssetName)
        FileProvider.getUriForFile(this, authority, destinationFile)
    }
    resolver.copyFile(insertedUri, downloadedDataPath)
    return insertedUri
}

fun Context.fromNioPathToContentUri(nioPath: java.nio.file.Path): Uri = this.pathToUri(nioPath.toOkioPath(), null)

fun Context.pathToUri(assetDataPath: Path, assetName: String?): Uri =
    shareableFileProviderUri(assetDataPath.toFile(), assetName ?: assetDataPath.name)

fun Uri.getMimeType(context: Context): String? {
    val mimeType: String? = if (this.scheme == ContentResolver.SCHEME_CONTENT) {
        context.contentResolver.getType(this)
    } else {
        // If scheme is a File
        // This will replace white spaces with %20 and also other special characters.
        // This will avoid returning null values on file name with spaces and special characters.
        val fileExtension = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(this.path?.let { File(it) }).toString())
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExtension.lowercase(Locale.getDefault()))
    }
    return mimeType
}

/**
 * Resamples the images if needed and copies them to the temp path [tempCachePath]
 * If desired, the metadata can be removed from the image according to [shouldRemoveMetadata]
 *
 * @param context the context
 * @param tempCachePath the path where the image will be copied
 * @param sizeClass the desired size class of the image [ImageSizeClass]
 * @param shouldRemoveMetadata whether to remove metadata from the image defaults to false
 */
suspend fun Uri.resampleImageAndCopyToTempPath(
    context: Context,
    tempCachePath: Path,
    sizeClass: ImageSizeClass = Medium,
    shouldRemoveMetadata: Boolean = false,
    dispatcher: DispatcherProvider = DefaultDispatcherProvider()
): Long {
    return withContext(dispatcher.io()) {
        val originalImage = toByteArray(context, dispatcher)
        if (originalImage.isEmpty()) return@withContext 0L // if the image is empty, resampling it would cause an exception

        val mimeType = this@resampleImageAndCopyToTempPath.getMimeType(context)
        if (mimeType == "image/gif") {
            // GIFs are not resampled, it takes long and usually GIFs are small enough to be shared as is.
            // If the GIF is too large, the user will be informed about that, just like for all other files.
            originalImage.writeToFile(tempCachePath.toFile())
        } else {
            ImageUtil.resample(originalImage, sizeClass, shouldRemoveMetadata)
                .writeToFile(tempCachePath.toFile())
        }
    }
}

private fun ByteArray.writeToFile(file: File): Long =
    try {
        file.setWritable(true)
        file.outputStream().use { it.write(this) }
        this.size.toLong()
    } catch (e: FileNotFoundException) {
        appLogger.e("[ResampleImage] Cannot find the file to write: ${e::class.simpleName}")
        throw e
    } catch (e: IOException) {
        appLogger.e("[ResampleImage] I/O error while writing the image: ${e::class.simpleName}")
        throw e
    }

fun Context.getFileName(uri: Uri): String? = when (uri.scheme) {
    ContentResolver.SCHEME_CONTENT -> getContentFileName(uri)
    else -> uri.path?.let(::File)?.name
}

private fun Context.getContentFileName(uri: Uri): String? = runCatching {
    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        cursor.moveToFirst()
        return@use cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME).let(cursor::getString)
    }
}.getOrNull()

fun Context.startFileShareIntent(path: Path, assetName: String?) {
    val fileURI = fileShareUri(path, assetName)
    val shareIntent = Intent(Intent.ACTION_SEND)
    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    shareIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
    shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    shareIntent.putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.export_media_subject_title))

    shareIntent.putExtra(Intent.EXTRA_STREAM, fileURI)
    assetName?.let { shareIntent.putExtra(Intent.EXTRA_SUBJECT, it) }
    shareIntent.type = fileURI.getMimeType(context = this)
    startShareIntentWithTrustedWireTarget(shareIntent)
}

fun Context.fileShareUri(path: Path, assetName: String?): Uri =
    shareableFileProviderUri(path.toFile(), assetName ?: path.name)

fun saveFileToDownloadsFolder(assetName: String, assetDataPath: Path, assetDataSize: Long, context: Context): Uri =
    context.saveFileDataToDownloadsFolder(assetName, assetDataPath, assetDataSize)

fun saveFileDataToMediaFolder(assetName: String, assetDataPath: Path, assetDataSize: Long, assetMimeType: String, context: Context): Uri? =
    context.saveFileDataToMediaFolder(assetName, assetDataPath, assetDataSize, assetMimeType)

fun Context.multipleFileSharingIntent(uris: ArrayList<Uri>): Intent {

    val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    return intent
}

fun Context.getUrisOfFilesInDirectory(dir: File): ArrayList<Uri> {

    val files = ArrayList<Uri>()

    dir.listFiles()?.forEach {
        val uri = shareableFileProviderUri(it)
        files.add(uri)
    }

    return files
}

fun openAssetFileWithExternalApp(
    assetDataPath: Path,
    context: Context,
    assetName: String?,
    assetType: String? = null,
    onError: () -> Unit
) {
    try {
        val assetUri = context.pathToUri(assetDataPath, assetName)
        val mimeType = assetType ?: assetUri.getMimeType(context)
        // Set intent and launch
        val intent = Intent()
        intent.apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setDataAndType(assetUri, mimeType)
        }
        context.startActivity(intent)
    } catch (e: java.lang.IllegalArgumentException) {
        appLogger.e("The file couldn't be found on the internal storage: ${e::class.simpleName}")
        onError()
    } catch (noActivityFoundException: ActivityNotFoundException) {
        appLogger.e("Couldn't find a proper app to process the asset")
        onError()
    }
}

fun openAssetUrlWithExternalApp(
    url: String,
    mimeType: String,
    context: Context,
    onError: () -> Unit
) {
    try {
        val intent = Intent()
        intent.apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setDataAndType(Uri.parse(url), mimeType)
        }
        context.startActivity(intent)
    } catch (e: java.lang.IllegalArgumentException) {
        appLogger.e("The file couldn't be found on the internal storage: ${e::class.simpleName}")
        onError()
    } catch (noActivityFoundException: ActivityNotFoundException) {
        appLogger.e("Couldn't find a proper app to process the asset")
        onError()
    }
}

fun shareAssetFileWithExternalApp(assetDataPath: Path, context: Context, assetName: String?, onError: () -> Unit) {
    try {
        val assetUri = context.pathToUri(assetDataPath, assetName)
        val mimeType = assetUri.getMimeType(context)
        // Set intent and launch
        val intent = Intent()
        intent.apply {
            action = Intent.ACTION_SEND
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setDataAndType(assetUri, mimeType)
            putExtra(Intent.EXTRA_STREAM, assetUri)
        }
        context.startActivity(context.externalShareChooserIntent(intent))
    } catch (e: java.lang.IllegalArgumentException) {
        appLogger.e("The file couldn't be found on the internal storage: ${e::class.simpleName}")
        onError()
    } catch (noActivityFoundException: ActivityNotFoundException) {
        appLogger.e("Couldn't find a proper app to process the asset")
        onError()
    }
}

inline fun <reified T : Parcelable> Intent.parcelable(key: String): T? = when {
    Build.VERSION.SDK_INT >= SDK_VERSION -> getParcelableExtra(key, T::class.java)
    else -> @Suppress("DEPRECATION") getParcelableExtra(key) as? T
}

inline fun <reified T : Parcelable> Intent.parcelableArrayList(key: String): ArrayList<T>? = when {
    Build.VERSION.SDK_INT >= SDK_VERSION -> getParcelableArrayListExtra(key, T::class.java)
    else -> @Suppress("DEPRECATION") getParcelableArrayListExtra(key)
}

fun Uri.getMetadataFromUri(context: Context): FileMetaData {
    return context.contentResolver.query(this, null, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val displayName = cursor.getValidDisplayName()
            val mimeType = cursor.getValidMimeType()
            val size = cursor.getValidSize()
            FileMetaData(displayName, size, mimeType)
        } else {
            FileMetaData()
        }
    } ?: FileMetaData()
}

private fun Cursor.getValidDisplayName(): String =
    getColumnIndex(DISPLAY_NAME).run { takeIf { it > -1 }?.let { getString(it) } ?: "" }

private fun Cursor.getValidMimeType(): String =
    getColumnIndex(MIME_TYPE).run { takeIf { it > -1 }?.let { getString(it) } ?: "" }

private fun Cursor.getValidSize(): Long =
    getColumnIndex(SIZE).run { takeIf { it > -1 }?.let { getLong(it) } ?: 0L }

data class FileMetaData(val name: String = "", val sizeInBytes: Long = 0L, val mimeType: String = "")

fun isImageFile(mimeType: String?): Boolean {
    return mimeType != null && mimeType.startsWith("image/")
}

fun isVideoFile(mimeType: String?): Boolean {
    return mimeType != null && mimeType.startsWith("video/")
}

fun isAudioFile(mimeType: String?): Boolean {
    return mimeType != null && mimeType.startsWith("audio/")
}

fun isPdfFile(mimeType: String?): Boolean {
    return mimeType != null && mimeType == "application/pdf"
}

fun isText(mimeType: String?): Boolean {
    return mimeType != null && mimeType.startsWith("text/")
}

fun Context.getDeviceIdString(): String? {

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        return Settings.Secure.getString(this.contentResolver, Settings.Secure.ANDROID_ID)
    }

    return null
}

fun Context.getGitBuildId(): String = runCatching {
    assets.open("version.txt").use { inputStream ->
        inputStream.bufferedReader().use { it.readText() }
    }
}.getOrDefault("")

suspend fun Context.getDependenciesVersion(): Map<String, String?> = withContext(Dispatchers.IO) {
    assets.open("dependencies_version.json").use { inputStream ->
        inputStream.bufferedReader().use { it.readText() }
    }.let {
        Json.decodeFromString(it)
    }
}

/** Failure while saving to Downloads. The message holds only counts and fixed text, so it is safe to log. */
class DownloadsSaveException(message: String) : IOException(message)

@Suppress("TooGenericExceptionCaught") // setDataSource throws a bare RuntimeException
fun getAudioLengthInMs(dataPath: Path, mimeType: String): Long =
    if (isAudioMimeType(mimeType)) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(dataPath.toFile().absolutePath)
            val rawDuration = retriever
                .extractMetadata(METADATA_KEY_DURATION)
                ?.toLong() ?: 0L
            rawDuration.milliseconds.inWholeMilliseconds
        } catch (e: RuntimeException) {
            // Unreadable or empty file, e.g. a recording cut short by a dead audioserver.
            appLogger.e("Could not read audio length, using 0: ${e::class.simpleName}")
            0L
        } finally {
            retriever.release()
        }
    } else {
        0L
    }

private const val ATTACHMENT_FILENAME = "attachment"
const val SDK_VERSION = 33
const val SUPPORTED_AUDIO_MIME_TYPE = "audio/wav"
