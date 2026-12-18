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
package com.wire.android.media.audiomessage

import android.media.MediaPlayer
import android.net.Uri
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

class RecordAudioMessagePlayerTest {
    private val file = File("preview.wav")
    private val mediaPlayer = mockk<MediaPlayer>(relaxed = true)
    private val completion = slot<MediaPlayer.OnCompletionListener>()
    private var playing = false

    @BeforeEach
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.fromFile(file) } returns mockk()
        every { mediaPlayer.setOnCompletionListener(capture(completion)) } returns Unit
        every { mediaPlayer.start() } answers { playing = true }
        every { mediaPlayer.pause() } answers { playing = false }
        every { mediaPlayer.isPlaying } answers { playing }
        every { mediaPlayer.currentPosition } returns 100
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Uri::class)
    }

    @Test
    fun previewReadsPositionEvery100MillisecondsUntilStoppedOrReleased() = runTest {
        val player = RecordAudioMessagePlayer(mockk(), mediaPlayer, mockk(relaxed = true), backgroundScope)
        backgroundScope.launch { player.audioMessageStateFlow.collect {} }
        runCurrent()

        advanceTimeBy(1_000)
        player.playAudio(file)
        advanceTimeBy(99)
        runCurrent()
        verify(exactly = 0) { mediaPlayer.currentPosition }

        advanceTimeBy(1)
        runCurrent()
        verify(exactly = 1) { mediaPlayer.currentPosition }
        advanceTimeBy(200)
        runCurrent()
        verify(exactly = 3) { mediaPlayer.currentPosition }

        player.stop()
        advanceTimeBy(1_000)
        verify(exactly = 3) { mediaPlayer.currentPosition }

        player.playAudio(file)
        advanceTimeBy(100)
        runCurrent()
        verify(exactly = 4) { mediaPlayer.currentPosition }
        player.close()
        advanceTimeBy(1_000)
        verify(exactly = 4) { mediaPlayer.currentPosition }
        verify(exactly = 1) { mediaPlayer.release() }
    }

    @Test
    fun previewPollsOnlyDuringPlaybackAndStillAllowsSeekingWhilePaused() = runTest {
        val player = RecordAudioMessagePlayer(mockk(), mediaPlayer, mockk(relaxed = true), backgroundScope)
        var state = AudioState.DEFAULT
        backgroundScope.launch { player.audioMessageStateFlow.collect { state = it } }
        runCurrent()

        player.playAudio(file)
        advanceTimeBy(101)
        assertEquals(100, state.currentPositionInMs)

        player.playAudio(file)
        player.setPosition(50)
        clearMocks(mediaPlayer, answers = false)
        advanceTimeBy(1_000)
        assertEquals(AudioMediaPlayingState.Paused, state.audioMediaPlayingState)
        assertEquals(50, state.currentPositionInMs)
        verify(exactly = 0) { mediaPlayer.isPlaying }

        player.playAudio(file)
        advanceTimeBy(101)
        assertEquals(100, state.currentPositionInMs)
        playing = false
        completion.captured.onCompletion(mediaPlayer)
        clearMocks(mediaPlayer, answers = false)
        advanceTimeBy(1_000)
        assertEquals(AudioMediaPlayingState.Completed, state.audioMediaPlayingState)
        assertEquals(0, state.currentPositionInMs)
        verify(exactly = 0) { mediaPlayer.isPlaying }
    }
}
