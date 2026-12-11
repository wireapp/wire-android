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

package com.wire.android

import android.content.ComponentCallbacks2
import com.wire.android.WireApplication.Companion.MemoryLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

@Suppress("DEPRECATION")
class WireApplicationMemoryLevelTest {

    @ParameterizedTest(name = "level {0} is pressure: {1}")
    @MethodSource("levels")
    fun `given a trim level, then it is memory pressure only when the system is short of memory`(level: Int, isPressure: Boolean) {
        assertEquals(isPressure, MemoryLevel.byLevel(level).isPressure)
    }

    companion object {
        private const val UNKNOWN_LEVEL = 99

        @JvmStatic
        fun levels() = listOf(
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, false),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, false),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, false),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, true),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, true),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_MODERATE, true),
            Arguments.of(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, true),
            Arguments.of(UNKNOWN_LEVEL, true),
        )
    }
}
