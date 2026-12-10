package com.wire.android.util

import android.app.Application
import androidx.exifinterface.media.ExifInterface
import com.wire.android.framework.FakeKaliumFileSystem
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ImageUtilTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `given an invalid JPEG, returns no dimensions`() {
        val fileSystem = FakeKaliumFileSystem()
        val path = fileSystem.tempFilePath("invalid.jpg")
        fileSystem.sink(path).buffer().use { it.writeUtf8("invalid image data") }

        assertNull(ImageUtil.extractImageWidthAndHeight(fileSystem, path))
    }

    @Test
    fun `given a landscape JPEG with 90 degree EXIF rotation, reads portrait dimensions`() {
        val jpeg = temporaryFolder.newFile("rotated.jpg")
        javaClass.getResourceAsStream("/rich-exif-sample.jpg")!!.use { input ->
            jpeg.outputStream().use { output -> input.copyTo(output) }
        }
        ExifInterface(jpeg).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val fileSystem = FakeKaliumFileSystem()
        val path = fileSystem.tempFilePath(jpeg.name)
        fileSystem.sink(path).buffer().use { it.write(jpeg.readBytes()) }

        assertEquals(480 to 640, ImageUtil.extractImageWidthAndHeight(fileSystem, path))
    }

    @Test
    fun `given an image with exif metadata, when resampling and removal marked, then output should not contain metadata`() {
        val originalImage = File(javaClass.getResource("/rich-exif-sample.jpg")!!.path)

        // when
        val resampledImage = ImageUtil.resample(originalImage.readBytes(), ImageUtil.ImageSizeClass.Medium, shouldRemoveMetadata = true)
        val exif = ExifInterface(resampledImage.inputStream())

        // then
        assertTrue(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) == null)
        assertTrue(exif.getAttribute(ExifInterface.TAG_DATETIME) == null)
    }

    @Test
    fun `given an image with exif metadata, when resampling and removal not marked, then output should contain metadata`() {
        // given
        val originalImage = File(javaClass.getResource("/rich-exif-sample.jpg")!!.path)

        // when
        val resampledImage = ImageUtil.resample(originalImage.readBytes(), ImageUtil.ImageSizeClass.Medium, shouldRemoveMetadata = false)
        val exif = ExifInterface(resampledImage.inputStream())

        // then
        assertTrue(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null)
        assertTrue(exif.getAttribute(ExifInterface.TAG_DATETIME) != null)
    }
}
