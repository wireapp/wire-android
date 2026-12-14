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
package com.wire.android.tests.core.fixtures

import android.app.Activity
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

// TC-13088 opens this recorder after pressing Back during a Wire recording. It runs in the
// separate UI-test APK, captures microphone audio and plays it to verify microphone access.
// This keeps the check consistent across phones with different built-in recorder apps.
class AudioRecorderActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private lateinit var status: TextView
    private lateinit var recording: File
    private var startedAt = 0L
    private var capturedAudio = false

    private val checkInput = object : Runnable {
        override fun run() {
            runRecorderAction {
                val activeRecorder = recorder ?: return@runRecorderAction
                capturedAudio = capturedAudio || activeRecorder.maxAmplitude > 0
                if (capturedAudio && SystemClock.elapsedRealtime() - startedAt >= CAPTURE_MILLIS) {
                    status.text = "Recorder captured audio"
                    return@runRecorderAction
                }
                handler.postDelayed(this, INPUT_POLL_MILLIS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recording = File(cacheDir, "microphone-release.m4a")
        status = TextView(this).apply { text = "Recorder ready" }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                addView(status)
                addView(
                    Button(context).apply {
                        isAllCaps = false
                        text = "Record microphone"
                        setOnClickListener { runRecorderAction(::startRecording) }
                    }
                )
                addView(
                    Button(context).apply {
                        isAllCaps = false
                        text = "Stop microphone"
                        setOnClickListener { runRecorderAction(::stopRecording) }
                    }
                )
                addView(
                    Button(context).apply {
                        isAllCaps = false
                        text = "Play microphone recording"
                        setOnClickListener { runRecorderAction(::playRecording) }
                    }
                )
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun startRecording() {
        check(recorder == null)
        capturedAudio = false
        recorder = MediaRecorder()
        requireNotNull(recorder).apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(recording.absolutePath)
            prepare()
            start()
        }
        startedAt = SystemClock.elapsedRealtime()
        status.text = "Recorder recording"
        handler.post(checkInput)
    }

    private fun stopRecording() {
        handler.removeCallbacks(checkInput)
        try {
            requireNotNull(recorder).stop()
            check(capturedAudio && recording.length() > 0) { "No microphone audio was captured" }
            status.text = "Recorder stopped"
        } finally {
            recorder?.release()
            recorder = null
        }
    }

    private fun playRecording() {
        player?.release()
        player = MediaPlayer()
        requireNotNull(player).apply {
            setDataSource(recording.absolutePath)
            prepare()
            setOnCompletionListener { status.text = "Recorder playback completed" }
            setOnErrorListener { _, what, extra ->
                releaseAudioResources()
                status.text = "Recorder error: playback failed ($what, $extra)"
                true
            }
            status.text = "Recorder playing"
            start()
        }
    }

    // Keep acquisition/encoding failures inside the fixture so JUnit can save normal failure evidence.
    private fun runRecorderAction(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            releaseAudioResources()
            status.text = "Recorder error: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun releaseAudioResources() {
        handler.removeCallbacks(checkInput)
        runCatching { recorder?.release() }
        recorder = null
        runCatching { player?.release() }
        player = null
    }

    override fun onStop() {
        releaseAudioResources()
        super.onStop()
    }

    override fun onDestroy() {
        recording.delete()
        super.onDestroy()
    }

    private companion object {
        const val CAPTURE_MILLIS = 3_000L
        const val INPUT_POLL_MILLIS = 100L
    }
}
