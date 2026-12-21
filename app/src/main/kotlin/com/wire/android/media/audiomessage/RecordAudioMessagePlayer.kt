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
package com.wire.android.media.audiomessage

import android.content.Context
import android.media.MediaPlayer
import androidx.core.net.toUri
import com.wire.android.di.ApplicationScope
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.File

class RecordAudioMessagePlayer @Inject constructor(
    private val context: Context,
    private val audioMediaPlayer: MediaPlayer,
    private val audioFocusHelper: AudioFocusHelper,
    @ApplicationScope private val scope: CoroutineScope
) {
    private var currentAudioFile: File? = null
    private var audioState: AudioState = AudioState.DEFAULT
    private val isPlaying = MutableStateFlow(false)

    init {
        audioMediaPlayer.setOnCompletionListener {
            isPlaying.value = false
            if (currentAudioFile != null) {
                audioMessageStateUpdate.tryEmit(
                    RecordAudioMediaPlayerStateUpdate.RecordAudioMediaPlayingStateUpdate(
                        AudioMediaPlayingState.Completed
                    )
                )
                seekToAudioPosition.tryEmit(0)
            }
        }

        audioFocusHelper.setListener(
            onPauseCurrentAudio = { scope.launch { pause() } },
            onResumeCurrentAudio = { scope.launch { resumeAudio() } }
        )
    }

    private val audioMessageStateUpdate =
        MutableSharedFlow<RecordAudioMediaPlayerStateUpdate>(
            extraBufferCapacity = 1
        )

    // The recorder ViewModel outlives its panel. Only poll while a preview is playing.
    private val mediaPlayerPosition = isPlaying.flatMapLatest { playing ->
        if (!playing) return@flatMapLatest emptyFlow()
        flow {
            while (true) {
                delay(UPDATE_POSITION_INTERVAL_IN_MS)
                if (currentAudioFile != null && audioMediaPlayer.isPlaying) {
                    emit(audioMediaPlayer.currentPosition)
                }
            }
        }.distinctUntilChanged()
    }

    private val seekToAudioPosition =
        MutableSharedFlow<Int>(
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            extraBufferCapacity = 1
        )

    private val positionChangedUpdate = merge(mediaPlayerPosition, seekToAudioPosition)
        .map { position ->
            currentAudioFile?.let {
                RecordAudioMediaPlayerStateUpdate.PositionChangeUpdate(position)
            }
        }.filterNotNull()

    // Flow collecting the audio message state updates as well as the audio position updates.
    // The collected value is updated for our single recorded audio.
    // The audio position can be either updated manually by the user or from the Slider component or
    // from the player itself.
    val audioMessageStateFlow: Flow<AudioState> =
        merge(positionChangedUpdate, audioMessageStateUpdate).map { audioStateUpdate ->
            when (audioStateUpdate) {
                is RecordAudioMediaPlayerStateUpdate.RecordAudioMediaPlayingStateUpdate -> {
                    audioState = audioState.copy(
                        audioMediaPlayingState = audioStateUpdate.audioMediaPlayingState
                    )
                }

                is RecordAudioMediaPlayerStateUpdate.PositionChangeUpdate -> {
                    audioState = audioState.copy(
                        currentPositionInMs = audioStateUpdate.position
                    )
                }

                is RecordAudioMediaPlayerStateUpdate.TotalTimeUpdate -> {
                    audioState = audioState.copy(
                        totalTimeInMs = AudioState.TotalTimeInMs.Known(
                            value = audioStateUpdate.totalTimeInMs
                        )
                    )
                }
            }

            audioState
        }

    suspend fun playAudio(
        audioFile: File
    ) {
        if (currentAudioFile != null && audioFile.name == currentAudioFile?.name) {
            resumeOrPauseAudio()
        } else {
            stopCurrentlyPlayingAudioMessage()
            playAudioMessage(
                audioFile = audioFile,
                position = previouslyResumedPosition()
            )
        }
    }

    private fun previouslyResumedPosition(): Int =
        if (audioState.audioMediaPlayingState == AudioMediaPlayingState.Completed) {
            0
        } else {
            audioState.currentPositionInMs
        }

    private suspend fun stopCurrentlyPlayingAudioMessage() {
        if (currentAudioFile != null) {
            stop()
        }
    }

    private suspend fun resumeOrPauseAudio() {
        if (audioMediaPlayer.isPlaying) {
            pause()
            audioFocusHelper.abandon()
        } else {
            audioFocusHelper.request()
            resumeAudio()
        }
    }

    private suspend fun playAudioMessage(
        audioFile: File,
        position: Int
    ) {
        currentAudioFile = audioFile

        audioMediaPlayer.setDataSource(
            context,
            audioFile.toUri()
        )
        audioFocusHelper.request()
        audioMediaPlayer.prepare()
        audioMediaPlayer.seekTo(position)
        resumeAudio()

        audioMessageStateUpdate.emit(
            RecordAudioMediaPlayerStateUpdate.TotalTimeUpdate(
                totalTimeInMs = audioMediaPlayer.duration
            )
        )
    }

    suspend fun setPosition(position: Int) {
        if (currentAudioFile != null) {
            audioMediaPlayer.seekTo(position)
            seekToAudioPosition.emit(position)
        }
    }

    private suspend fun resumeAudio() {
        if (currentAudioFile != null) {
            audioMediaPlayer.start()
            isPlaying.value = true
            audioMessageStateUpdate.emit(
                RecordAudioMediaPlayerStateUpdate.RecordAudioMediaPlayingStateUpdate(
                    audioMediaPlayingState = AudioMediaPlayingState.Playing
                )
            )
        }
    }

    private suspend fun pause() {
        if (currentAudioFile != null) {
            audioMediaPlayer.pause()
            isPlaying.value = false
            audioMessageStateUpdate.emit(
                RecordAudioMediaPlayerStateUpdate.RecordAudioMediaPlayingStateUpdate(
                    AudioMediaPlayingState.Paused
                )
            )
        }
    }

    suspend fun stop() {
        isPlaying.value = false
        currentAudioFile = null
        audioMediaPlayer.reset()
        audioMessageStateUpdate.emit(
            RecordAudioMediaPlayerStateUpdate.RecordAudioMediaPlayingStateUpdate(
                audioMediaPlayingState = AudioMediaPlayingState.Stopped
            )
        )
    }

    fun close() {
        isPlaying.value = false
        currentAudioFile = null
        audioFocusHelper.abandon()
        audioMediaPlayer.release()
    }

    private companion object {
        const val UPDATE_POSITION_INTERVAL_IN_MS = 100L
    }
}
