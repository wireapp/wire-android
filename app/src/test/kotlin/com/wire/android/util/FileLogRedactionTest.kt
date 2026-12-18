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
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Severity
import com.wire.android.appLogger
import com.wire.kalium.logger.KaliumLogLevel
import com.wire.kalium.logger.KaliumLogger
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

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

        assertTrue(result == null)
        assertNothingLoggedAbout(sample.name, sample.parentFile!!.name)
        assertTrue(logged.any { it.contains("file") })
    }

    @Test
    fun givenMissingDestinationFolder_whenResamplingImage_thenLogsNoPathOrFileName() = runTest {
        val source = tempDir.newFile("sample-secret-name.gif").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val destination = File(tempDir.root, "missing-folder/sample-secret-out.gif")

        runCatching { Uri.fromFile(source).resampleImageAndCopyToTempPath(context, destination.toOkioPath()) }

        assertNothingLoggedAbout("sample-secret", "missing-folder")
    }
}
