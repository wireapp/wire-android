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

data class VideoPlaybackState(
    val isPlaying: Boolean = false,
    val isStarted: Boolean = false,
    val isCompleted: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val currentPositionMs: Int = 0,
    val durationMs: Int = 0,
    val hasError: Boolean = false,
)
