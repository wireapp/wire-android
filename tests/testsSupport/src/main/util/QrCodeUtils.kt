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
package util

import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.EnumMap

fun profileQrLink(profileLink: String): String {
    val qualifiedId = requireNotNull(Uri.parse(profileLink).getQueryParameter("id"))
    return "wire://user/${qualifiedId.substringAfter('@')}/${qualifiedId.substringBefore('@')}"
}

fun generateQRCode(text: String, size: Int = 512): Bitmap {
    val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
        put(EncodeHintType.CHARACTER_SET, "UTF-8")
        put(EncodeHintType.MARGIN, 1) // Border size
        put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.H)
    }

    val bitMatrix: BitMatrix = MultiFormatWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        size,
        size,
        hints
    )

    val width = bitMatrix.width
    val height = bitMatrix.height
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    for (x in 0 until width) {
        for (y in 0 until height) {
            bitmap.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }

    return bitmap
}

fun decodeQRCode(bitmap: Bitmap): String? {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
    val image = BinaryBitmap(HybridBinarizer(source))
    return try {
        QRCodeReader().decode(image).text
    } catch (_: NotFoundException) {
        // A rendered QR can be readable even when finder detection fails; read its grid directly.
        try {
            QRCodeReader().decode(image, mapOf(DecodeHintType.PURE_BARCODE to true)).text
        } catch (_: NotFoundException) {
            null
        }
    }
}

// Decode only the caller's screen area, retrying unreadable images through the caller's existing wait.
fun qrCodeInScreenArea(bounds: Rect): String? {
    if (bounds.isEmpty) return null
    val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    try {
        val area = Bitmap.createBitmap(screenshot, bounds.left, bounds.top, bounds.width(), bounds.height())
        return try {
            decodeQRCode(area)
        } catch (_: ReaderException) {
            null
        } finally {
            if (area !== screenshot) area.recycle()
        }
    } finally {
        screenshot.recycle()
    }
}
