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

import android.content.ContentResolver.SCHEME_CONTENT
import android.content.ContentResolver.SCHEME_FILE
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.wire.kalium.logic.data.asset.KaliumFileSystem
import okio.Path
import okio.buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sqrt

const val DEFAULT_FILE_MIME_TYPE = "file/*"

object ImageUtil {

    /**
     * The use size class of an image. Medium for images in conversations, small for Avatars
     */
    enum class ImageSizeClass {
        Medium, Small
    }

    /**
     * Reads the image dimensions after applying its EXIF orientation, or returns null if the dimensions cannot be decoded.
     */
    fun extractImageWidthAndHeight(kaliumFileSystem: KaliumFileSystem, imageDataPath: Path): Pair<Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        kaliumFileSystem.source(imageDataPath).buffer().use { source ->
            BitmapFactory.decodeStream(source.inputStream(), null, bounds)
        }
        val width = bounds.outWidth
        val height = bounds.outHeight

        if (width <= 0 || height <= 0) return null

        val orientation = try {
            kaliumFileSystem.source(imageDataPath).buffer().use { source ->
                ExifInterface(source.inputStream())
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
            }
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_UNDEFINED
        }
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> height to width
            else -> width to height
        }
    }

    /**
     * Resamples, downscales and normalizes rotation of an image based on its intended [ImageSizeClass] use.
     * Also takes care of removing metadata before resampling if needed.
     * Works with any image format Android can decode; the result is a PNG if the image has transparency, otherwise a JPEG.
     *
     * @param byteArray the ByteArray representing the image
     * @param sizeClass the indented size class use case
     * @param shouldRemoveMetadata whether to remove metadata before resampling
     * @return ByteArray the resampled, downscaled and rotation normalized image or the original image if there was no need for downscaling
     */
    fun resample(byteArray: ByteArray, sizeClass: ImageSizeClass, shouldRemoveMetadata: Boolean = false): ByteArray {
        return if (shouldRemoveMetadata) {
            removeMetadataAndResample(byteArray, sizeClass)
        } else {
            resample(byteArray, sizeClass)
        }
    }

    private fun resample(byteArray: ByteArray, sizeClass: ImageSizeClass): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray.size)
        val targetDimension = dimensionForSizeClass(sizeClass)
        if (shouldScale(bitmap, targetDimension)) {
            val exifInterface = ExifInterface(byteArray.inputStream())
            return rewriteBitmap(scaleBitmap(bitmap, targetDimension, exifInterface), sizeClass)
        }
        return byteArray
    }

    private fun removeMetadataAndResample(byteArray: ByteArray, sizeClass: ImageSizeClass): ByteArray {
        val exifInterface = ExifInterface(byteArray.inputStream())
        val bitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray.size).removeExifMetadata(exifInterface)
        val targetDimension = dimensionForSizeClass(sizeClass)
        return if (shouldScale(bitmap, targetDimension)) {
            rewriteBitmap(scaleBitmap(bitmap, targetDimension, exifInterface), sizeClass)
        } else {
            rewriteBitmap(bitmap, sizeClass)
        }
    }

    private fun rewriteBitmap(
        scaledBitmap: Bitmap,
        sizeClass: ImageSizeClass
    ): ByteArray {
        val output = ByteArrayOutputStream()
        if (scaledBitmap.hasAlpha()) {
            scaledBitmap.compress(Bitmap.CompressFormat.PNG, 0, output)
        } else {
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, compressionFactorForSizeClass(sizeClass), output)
        }
        return output.toByteArray()
    }

    private fun scaleBitmap(
        bitmap: Bitmap,
        targetDimension: Float,
        exifInterface: ExifInterface
    ): Bitmap {
        val size = scaledSizeForBitmap(bitmap, targetDimension)
        return Bitmap
            .createScaledBitmap(bitmap, size.first.toInt(), size.second.toInt(), true)
            .rotateImageToNormalOrientation(exifInterface)
    }

    // region Private

    // We will not require scaling if the image is within 30% of the target size
    private const val SCALE_FUDGE_FACTOR = 1.3F

    @Suppress("MagicNumber")
    private fun dimensionForSizeClass(sizeClass: ImageSizeClass): Float {
        return when (sizeClass) {
            ImageSizeClass.Small -> 280F
            ImageSizeClass.Medium -> 1448F
        }
    }

    @Suppress("MagicNumber")
    private fun compressionFactorForSizeClass(sizeClass: ImageSizeClass): Int {
        return when (sizeClass) {
            ImageSizeClass.Small -> 75
            ImageSizeClass.Medium -> 45
        }
    }

    @Suppress("MagicNumber")
    private fun scaledSizeForBitmap(bitmap: Bitmap, targetDimension: Float): Pair<Float, Float> {
        val scale1 = kotlin.math.max(targetDimension / bitmap.width, targetDimension / bitmap.height)
        val scale2 = targetDimension / sqrt((bitmap.width * bitmap.height).toFloat())
        val scale: Float = if (scale2.isFinite() && (scale2 < scale1)) {
            0.5F * (scale2 + scale1)
        } else {
            scale1
        }
        val width = ceil(scale * bitmap.width)
        val height = round(width / bitmap.width * bitmap.height)
        return width to height
    }

    private fun shouldScale(bitmap: Bitmap, targetDimension: Float): Boolean {
        val oneSizeIsTooLong = (bitmap.width > SCALE_FUDGE_FACTOR * targetDimension)
                || (bitmap.height > SCALE_FUDGE_FACTOR * targetDimension)
        val maxPixelCount = SCALE_FUDGE_FACTOR * targetDimension * targetDimension
        val pixelCountIsTooBig = bitmap.width * bitmap.height > maxPixelCount
        return (oneSizeIsTooLong && pixelCountIsTooBig)
    }

    // endregion
}

/**
 * Converts a Uri in the formats [SCHEME_CONTENT] or [SCHEME_FILE] into a Bitmap
 */
fun Uri.toBitmap(context: Context): Bitmap? {
    return when (scheme == SCHEME_CONTENT || scheme == SCHEME_FILE) {
        true -> context.contentResolver.openInputStream(this).use { stream -> BitmapFactory.decodeStream(stream) }
        false -> null // we don't want to convert app assets (ie: default avatar icon) into bitmap
    }
}

/**
 * Checks whether it is the URI of the image
 */
fun Uri.isImage(context: Context): Boolean = isImageFile(this.getMimeType(context))
