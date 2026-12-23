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
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Severity
import com.wire.android.appLogger
import com.wire.android.config.TestDispatcherProvider
import com.wire.kalium.logger.KaliumLogLevel
import com.wire.kalium.logger.KaliumLogger
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FileLogRedactionTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val fileManager = FileManager(context)
    private val originalAppLogger = appLogger
    private val logged = mutableListOf<String>()

    @Before
    fun captureAppLogger() {
        val writer = object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                logged += message
                throwable?.let { logged += it.toString() }
            }
        }
        appLogger = KaliumLogger(
            config = KaliumLogger.Config(initialLevel = KaliumLogLevel.DEBUG, initialLogWriterList = listOf(writer)),
            tag = "FileLogRedactionTest",
        )
    }

    @After
    fun restoreAppLogger() {
        appLogger = originalAppLogger
        unmockkStatic(FileProvider::class)
    }

    private fun assertNothingLoggedAbout(vararg secrets: String) {
        assertTrue("expected something to be logged", logged.isNotEmpty())
        secrets.forEach { secret ->
            assertTrue("log leaked '$secret': $logged", logged.none { it.contains(secret) })
        }
    }

    @Test
    fun givenUnsupportedUriScheme_whenImportingAsset_thenLogsSchemeButNoPathOrFileName() = runTest {
        val sample = tempDir.newFile("sample-secret-name.png")

        val result = fileManager.getAssetBundleFromUri(Uri.fromFile(sample), tempDir.newFolder("dest").toOkioPath().div("out"))

        assertNull(result)
        assertNothingLoggedAbout(sample.name, sample.parentFile!!.name)
        assertTrue(logged.any { it.contains("scheme: file") })
    }

    @Test
    fun givenMissingDestinationFolder_whenResamplingImage_thenLogsStepAndExceptionClassOnly() = runTest {
        val source = tempDir.newFile("sample-secret-name.gif").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val destination = File(tempDir.root, "missing-folder/sample-secret-out.gif")

        val failure = runCatching {
            Uri.fromFile(source).resampleImageAndCopyToTempPath(context, destination.toOkioPath())
        }.exceptionOrNull()

        assertTrue(failure is FileNotFoundException)

        assertNothingLoggedAbout("sample-secret", "missing-folder")
        assertTrue(logged.any { it.contains("[ResampleImage]") && it.contains("FileNotFoundException") })
    }

    @Test
    fun givenEmptyCache_whenSavingToDownloads_thenLogsPathFreeByteCounts() = runTest {
        val empty = tempDir.newFile("sample-secret-name.jpg")

        saveToDownloads(empty)

        assertNothingLoggedAbout("sample-secret", empty.parentFile!!.name)
        assertTrue(logged.any { it.contains("DownloadsSaveException") && it.contains("expectedBytes=100, cachedBytes=0") })
    }

    @Test
    fun givenMissingCacheFile_whenSavingToDownloads_thenLogsExceptionClassOnly() = runTest {
        val missing = File(tempDir.root, "sample-secret-name.jpg")

        saveToDownloads(missing)

        assertNothingLoggedAbout("sample-secret", tempDir.root.name)
        assertTrue(logged.any { it.contains("NoSuchFileException") })
    }

    private suspend fun saveToDownloads(source: File) {
        var failed = false
        fileManager.saveToExternalStorage(
            assetName = "sample-secret-name.jpg",
            assetDataPath = source.toOkioPath(),
            assetDataSize = 100L,
            dispatcher = TestDispatcherProvider(),
            onError = { failed = true },
        ) { }
        assertTrue(failed)
    }

    private fun failProviderWithPathInMessage(file: File) {
        mockkStatic(FileProvider::class)
        val failure = IllegalArgumentException("Failed to find configured root that contains ${file.path}")
        every { FileProvider.getUriForFile(any(), any(), any()) } throws failure
        every { FileProvider.getUriForFile(any(), any(), any(), any()) } throws failure
    }

    private fun assertOnlyStepAndClassLogged(secret: String) {
        assertNothingLoggedAbout(secret, tempDir.root.name)
        assertTrue(logged.any { it.contains("IllegalArgumentException") })
    }

    @Test
    fun givenProviderRejectsPath_whenOpeningFile_thenLogsStepAndExceptionClassOnly() {
        val file = tempDir.newFile("sample-secret-name.pdf")
        failProviderWithPathInMessage(file)
        var failed = false

        openAssetFileWithExternalApp(file.toOkioPath(), context, "sample-secret-name.pdf", null) { failed = true }

        assertTrue(failed)
        assertOnlyStepAndClassLogged("sample-secret")
    }

    @Test
    fun givenProviderRejectsPath_whenSharingFile_thenLogsStepAndExceptionClassOnly() {
        val file = tempDir.newFile("sample-secret-name.pdf")
        failProviderWithPathInMessage(file)
        var failed = false

        shareAssetFileWithExternalApp(file.toOkioPath(), context, "sample-secret-name.pdf") { failed = true }

        assertTrue(failed)
        assertOnlyStepAndClassLogged("sample-secret")
    }

    @Test
    fun givenStartActivityRejectsUrl_whenOpeningUrl_thenLogsStepAndExceptionClassOnly() {
        val url = "https://example.com/sample-secret-name.pdf"
        val rejecting = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                throw IllegalArgumentException("No handler for $url")
            }
        }
        var failed = false

        openAssetUrlWithExternalApp(url, "application/pdf", rejecting as Context) { failed = true }

        assertTrue(failed)
        assertNothingLoggedAbout("sample-secret", "example.com")
        assertEquals(true, logged.any { it.contains("IllegalArgumentException") })
    }
}
