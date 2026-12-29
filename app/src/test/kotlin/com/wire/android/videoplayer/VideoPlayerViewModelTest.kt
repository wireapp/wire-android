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
package com.wire.android.videoplayer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Severity
import com.wire.android.appLogger
import com.wire.kalium.logger.DelicateLogMaskingApi
import com.wire.kalium.logger.KaliumLogLevel
import com.wire.kalium.logger.KaliumLogger
import com.wire.kalium.logger.LogMasking
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.slot
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(DelicateLogMaskingApi::class)
class VideoPlayerViewModelTest {

    private val originalAppLogger = appLogger
    private val logged = mutableListOf<Pair<String, Throwable?>>()
    private val listener = slot<Player.Listener>()

    @Before
    fun setUp() {
        val writer = object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                logged += message to throwable
            }
        }
        appLogger = KaliumLogger(
            config = KaliumLogger.Config(initialLevel = KaliumLogLevel.DEBUG, initialLogWriterList = listOf(writer)),
            tag = "VideoPlayerViewModelTest",
        )
        // The line must hold no path even in a build that logs paths in full.
        LogMasking.showIdsAndLocalPaths = true

        val player = mockk<ExoPlayer>(relaxed = true)
        every { player.addListener(capture(listener)) } returns Unit
        mockkConstructor(ExoPlayer.Builder::class)
        every { anyConstructed<ExoPlayer.Builder>().build() } returns player
    }

    @After
    fun tearDown() {
        appLogger = originalAppLogger
        LogMasking.showIdsAndLocalPaths = false
        unmockkAll()
    }

    @Test
    fun `given local file, when playback fails, then only the source kind and error code are logged`() {
        failPlayback(localPath = "/data/user/0/com.wire/files/holiday.mp4", contentUrl = null)

        assertEquals(listOf("Playback failed for local file: $ERROR_CODE" to null), logged)
    }

    @Test
    fun `given signed link, when playback fails, then neither the link nor the exception is logged`() {
        failPlayback(localPath = null, contentUrl = "https://example.com/video.mp4?X-Amz-Signature=abc")

        assertEquals(listOf("Playback failed for remote url: $ERROR_CODE" to null), logged)
    }

    private fun failPlayback(localPath: String?, contentUrl: String?) {
        VideoPlayerViewModel(ApplicationProvider.getApplicationContext<Application>(), localPath, contentUrl, fileName = null)
        val error = mockk<PlaybackException> { every { errorCodeName } returns ERROR_CODE }
        listener.captured.onPlayerError(error)
    }

    private companion object {
        const val ERROR_CODE = "ERROR_CODE_IO_UNSPECIFIED"
    }
}
