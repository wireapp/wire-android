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
package com.wire.android.extensions

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/**
 * Runs a test outside touch mode, so that clickables can take focus (Compose 1.8+), whatever mode the previous test left
 * the display in.
 *
 * Apply it outside the Compose rule: before Android 13, a window that is already open doesn't pick up the change.
 * Touch mode belongs to the display and outlives the test process, so it is set back to touch afterwards.
 */
class KeyboardInputModeRule : ExternalResource() {
    override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    override fun after() = InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
}
