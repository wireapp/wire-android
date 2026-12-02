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
package com.wire.android.tests.core.pages

import android.Manifest
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.wire.android.tests.core.fixtures.AudioRecorderActivity
import org.junit.Assert.assertEquals
import uiautomatorutils.PermissionUtils.grantRuntimePermsForApp
import uiautomatorutils.UiSelectorParams
import uiautomatorutils.UiWaitUtils
import uiautomatorutils.UiWaitUtils.toBySelector

// Checks microphone capture in a separate app after leaving Wire during recording.
data class AudioRecorderPage(private val device: UiDevice) {
    private val recorderError = UiSelectorParams(textContains = "Recorder error:")
    private val ready = UiSelectorParams(text = "Recorder ready")
    private val record = UiSelectorParams(text = "Record microphone")
    private val captured = UiSelectorParams(text = "Recorder captured audio")
    private val stop = UiSelectorParams(text = "Stop microphone")
    private val stopped = UiSelectorParams(text = "Recorder stopped")
    private val play = UiSelectorParams(text = "Play microphone recording")
    private val completed = UiSelectorParams(text = "Recorder playback completed")

    fun open(): AudioRecorderPage {
        val context = InstrumentationRegistry.getInstrumentation().context
        grantRuntimePermsForApp(context.packageName, Manifest.permission.RECORD_AUDIO)
        context.startActivity(
            Intent(context, AudioRecorderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        UiWaitUtils.waitElement(ready)
        assertEquals("The separate recorder did not open", context.packageName, device.currentPackageName)
        return this
    }

    fun recordAudioAndPlayToCompletion(): AudioRecorderPage {
        UiWaitUtils.waitElement(record).click()
        // Requires actual microphone input; a silent capture must not pass as microphone release.
        assertRecorderStatus(captured)
        UiWaitUtils.waitElement(stop).click()
        assertRecorderStatus(stopped)
        UiWaitUtils.waitElement(play).click()
        assertRecorderStatus(completed)
        return this
    }

    private fun assertRecorderStatus(expected: UiSelectorParams) {
        val result = UiWaitUtils.waitAnyVisible(listOf(expected, recorderError))
            ?: throw AssertionError("Separate recorder did not reach ${expected.text}; check microphone input")
        assertEquals("Separate recorder failed: ${result.text}", expected.text, result.text)
    }

    fun close(): AudioRecorderPage {
        device.pressBack()
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = completed.toBySelector(),
            errorMessage = "The separate recorder did not close"
        )
        return this
    }
}
