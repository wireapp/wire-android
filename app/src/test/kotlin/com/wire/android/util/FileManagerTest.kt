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
package com.wire.android.util

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import com.wire.android.config.TestDispatcherProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FileManagerTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val fileManager = FileManager(context)

    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    @Test
    fun givenExtensionlessVideoName_whenOpeningExternally_thenProviderAndIntentIdentifyMp4() {
        val originalBytes = byteArrayOf(1, 2, 3, 4)
        val sourceFile = File.createTempFile("decoded-video", ".mp4", context.cacheDir).apply {
            writeBytes(originalBytes)
        }
        val displayName = "VideoFile"
        val resolver = context.contentResolver
        // Attach the provider to this test's cache directory before it creates a URI.
        requireNotNull(resolver.acquireContentProviderClient(context.getProviderAuthority())).close()

        fileManager.openWithExternalApp(sourceFile.toOkioPath(), displayName) {
            error("Opening the video failed")
        }

        val intent = requireNotNull(shadowOf(context).nextStartedActivity)
        val uri = requireNotNull(intent.data)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("video/mp4", intent.type)
        assertEquals("video/mp4", resolver.getType(uri))
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        requireNotNull(resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(displayName, cursor.getString(0))
        }
        val sharedBytes = requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
        assertArrayEquals(originalBytes, sharedBytes)
    }

    @Test
    fun givenContentUri_whenCheckingScheme_thenItIsAccepted() {
        fileManager.checkValidSchema("content://example.provider/assets/1".toUri())
    }

    @Test
    fun givenUnsupportedUriScheme_whenCheckingScheme_thenItIsRejected() {
        val unsupportedUris = listOf(
            "file:///data/asset.txt",
            "https://example.com/asset.txt",
            "data:text/plain,asset",
            "android.resource://com.example/raw/asset",
            "custom://example/asset",
            "asset-without-scheme.txt",
        )

        unsupportedUris.forEach { uri ->
            assertThrows("Expected $uri to be rejected", IllegalArgumentException::class.java) {
                fileManager.checkValidSchema(uri.toUri())
            }
        }
    }

    @Test
    fun givenMediaStoreRejectsInsert_whenSavingToExternalStorage_thenOnErrorIsCalledInsteadOfCrashing() = runTest {
        val sourceFile = tempDir.newFile("image.jpg").apply { writeText("data") }
        val contentResolver = mockk<ContentResolver> {
            every { insert(any(), any()) } throws IllegalStateException("Failed to build unique file")
        }
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getContentResolver(): ContentResolver = contentResolver
        }
        var isErrorReported = false
        var isFileSavedReported = false

        FileManager(context).saveToExternalStorage(
            assetName = "image.jpg",
            assetDataPath = sourceFile.toOkioPath(),
            assetDataSize = sourceFile.length(),
            dispatcher = TestDispatcherProvider(),
            onError = { isErrorReported = true },
        ) { isFileSavedReported = true }

        assertTrue(isErrorReported)
        assertFalse(isFileSavedReported)
    }

    @Test
    fun givenMediaStoreRejectsFirstInsert_whenSavingToExternalStorage_thenItRetriesWithAnotherNameAndSucceeds() = runTest {
        val sourceFile = tempDir.newFile("image.jpg").apply { writeText("data") }
        val insertedUri = Uri.parse("content://media/external/downloads/1")
        val insertedNames = mutableListOf<String?>()
        val savedBytes = ByteArrayOutputStream()
        val contentResolver = mockk<ContentResolver>(relaxed = true) {
            every { insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, any()) } answers {
                insertedNames += secondArg<ContentValues>().getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
                if (insertedNames.size == 1) throw IllegalStateException("Failed to build unique file") else insertedUri
            }
            every { openOutputStream(insertedUri) } returns savedBytes
            every { openInputStream(insertedUri) } answers { savedBytes.toByteArray().inputStream() }
        }
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getContentResolver(): ContentResolver = contentResolver
        }
        var isErrorReported = false
        var isFileSavedReported = false

        FileManager(context).saveToExternalStorage(
            assetName = "image.jpg",
            assetDataPath = sourceFile.toOkioPath(),
            assetDataSize = sourceFile.length(),
            dispatcher = TestDispatcherProvider(),
            onError = { isErrorReported = true },
        ) { isFileSavedReported = true }

        assertFalse(isErrorReported)
        assertTrue(isFileSavedReported)
        assertEquals(2, insertedNames.size)
        assertNotEquals(insertedNames[0], insertedNames[1])
    }

    @Test
    fun givenNonemptyAttachmentHasEmptyCacheFile_whenSaving_thenReportFailureBeforeCreatingDownload() = runTest {
        val sourcePath = tempDir.newFile("asset.zip").toOkioPath()
        val resolver = mockk<ContentResolver>()

        assertSaveFails(sourcePath, resolver)

        verify(exactly = 0) { resolver.insert(any(), any()) }
    }

    @Test
    fun givenNonemptyCacheFileProducesEmptyDownload_whenSaving_thenReportFailureAndRemoveDownload() = runTest {
        val sourcePath = tempDir.newFile("asset.zip").apply { writeText("data") }.toOkioPath()
        val destination = Uri.parse("content://media/external/downloads/1")
        val output = ByteArrayOutputStream()
        val resolver = mockk<ContentResolver> {
            every { insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, any()) } returns destination
            every { openOutputStream(destination) } returns output
            every { openInputStream(destination) } returns byteArrayOf().inputStream()
            every { delete(destination, null, null) } returns 1
        }

        assertSaveFails(sourcePath, resolver)

        assertArrayEquals("data".toByteArray(), output.toByteArray())
        verify(exactly = 1) { resolver.delete(destination, null, null) }
    }

    private suspend fun assertSaveFails(sourcePath: Path, resolver: ContentResolver) {
        val context = object : ContextWrapper(context) {
            override fun getContentResolver(): ContentResolver = resolver
        }
        var errorCount = 0
        FileManager(context).saveToExternalStorage(
            assetName = "asset.zip",
            assetDataPath = sourcePath,
            assetDataSize = 4L,
            dispatcher = TestDispatcherProvider(),
            onError = { errorCount++ },
            onFileSaved = { error("Expected the save to fail") }
        )
        assertEquals(1, errorCount)
    }
}
