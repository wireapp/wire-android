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

package com.wire.android.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.ResultReceiver
import com.wire.android.services.RestartService
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class RestartActivityTest {
    @Test
    fun opensWireOnceMainProcessHasExitedAndRestartScreenReceivesFocus() = withRestartScreen { screen, processExited, readyCalls ->
        val activity = screen.get()
        activity.onWindowFocusChanged(true)

        assertEquals(1, readyCalls.size)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(activity.isFinishing)

        processExited.value = true
        shadowOf(Looper.getMainLooper()).idle()
        activity.onWindowFocusChanged(true)

        assertEquals(WireActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun keepsWireInBackgroundIfUserLeavesDuringRestart() = withRestartScreen { screen, processExited, readyCalls ->
        val activity = screen.get()
        activity.onWindowFocusChanged(true)
        activity.onWindowFocusChanged(false)
        screen.pause().stop()
        assertEquals(1, readyCalls.size)
        assertTrue(activity.isFinishing)

        processExited.value = true
        shadowOf(Looper.getMainLooper()).idle()
        activity.onWindowFocusChanged(true)

        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun closesTheRestartScreenIfTheOldProcessDoesNotExit() = withRestartScreen { screen, _, _ ->
        val activity = screen.get()
        activity.onWindowFocusChanged(true)

        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)

        assertTrue(activity.isFinishing)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    private fun withRestartScreen(
        test: (ActivityController<RestartActivity>, MutableStateFlow<Boolean>, List<Unit>) -> Unit
    ) {
        val processExited = MutableStateFlow(false)
        val readyCalls = mutableListOf<Unit>()
        val callback = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                readyCalls += Unit
            }
        }
        val intent = Intent().putExtra(RestartActivity.EXTRA_READY, callback)
        mockkObject(RestartService.Companion)
        try {
            every { RestartService.mainProcessExited } returns processExited
            Robolectric.buildActivity(RestartActivity::class.java, intent).create().start().resume().use { screen ->
                test(screen, processExited, readyCalls)
            }
        } finally {
            unmockkObject(RestartService.Companion)
        }
    }
}
