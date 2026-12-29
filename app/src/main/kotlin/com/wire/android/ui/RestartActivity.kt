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

import android.content.Intent
import android.os.Bundle
import android.os.ResultReceiver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import com.wire.android.R
import com.wire.android.services.RestartService
import com.wire.android.ui.common.SettingUpWireScreenContent
import com.wire.android.ui.common.snackbar.LocalSnackbarHostState
import com.wire.android.ui.theme.WireTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps a window in the current task while the main process is replaced. Runs in :restart. */
class RestartActivity : ComponentActivity() {
    private var ready: ResultReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        ready = intent.getParcelableExtra<ResultReceiver>(EXTRA_READY)
        if (ready == null) {
            finish()
            return
        }
        setContent {
            CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                WireTheme {
                    SettingUpWireScreenContent(topBarTitleResId = R.string.restart_activity_progress)
                }
            }
        }
        lifecycleScope.launch {
            val exited = withTimeoutOrNull(HANDOFF_TIMEOUT_MS) { RestartService.mainProcessExited.first { it } }
            if (exited == null) {
                finish()
            } else if (hasWindowFocus() && !isFinishing) {
                openWire()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || isFinishing) return
        if (RestartService.mainProcessExited.value) {
            openWire()
        } else {
            ready?.send(0, null)
            ready = null
        }
    }

    private fun openWire() {
        startActivity(Intent(this, WireActivity::class.java))
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing) finish()
    }

    companion object {
        internal const val EXTRA_READY = "restart_activity_ready"
        private const val HANDOFF_TIMEOUT_MS = 3_000L
    }
}
