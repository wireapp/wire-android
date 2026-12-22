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
package com.wire.android.util.ui

import android.app.Application
import androidx.compose.ui.input.key.KeyEvent
import org.junit.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.view.KeyEvent as AndroidKeyEvent

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ContextMenuShortcutTest {

    @Test
    fun modifierVariantsAndRepeatsDoNotInvokeOptions() {
        var count = 0
        val modifiers = listOf(AndroidKeyEvent.META_CTRL_ON, AndroidKeyEvent.META_ALT_ON, AndroidKeyEvent.META_META_ON)
        modifiers.forEach { modifier ->
            val event = nativeEvent(AndroidKeyEvent.KEYCODE_F10, AndroidKeyEvent.META_SHIFT_ON or modifier)
            assertFalse(event.handleContextMenuShortcut { count++ })
        }
        assertFalse(nativeEvent(AndroidKeyEvent.KEYCODE_F10).handleContextMenuShortcut { count++ })
        assertFalse(
            nativeEvent(AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.META_SHIFT_ON).handleContextMenuShortcut {
                count++
            }
        )
        assertTrue(nativeEvent(AndroidKeyEvent.KEYCODE_MENU, repeat = 1).handleContextMenuShortcut { count++ })
        assertTrue(
            nativeEvent(AndroidKeyEvent.KEYCODE_F10, AndroidKeyEvent.META_SHIFT_ON).handleContextMenuShortcut {
                count++
            }
        )
        assertEquals(1, count)
    }

    private fun nativeEvent(keyCode: Int, modifiers: Int = 0, repeat: Int = 0) =
        KeyEvent(AndroidKeyEvent(0, 0, AndroidKeyEvent.ACTION_DOWN, keyCode, repeat, modifiers))
}
