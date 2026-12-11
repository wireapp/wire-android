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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import com.wire.android.R
import com.wire.android.appLogger
import com.wire.android.services.RestartService
import com.wire.android.ui.common.SettingUpWireScreenContent
import com.wire.android.ui.common.snackbar.LocalSnackbarHostState
import com.wire.android.ui.theme.WireTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps a window in the current task while the main process is replaced. Runs in :restart. */
class RestartActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var ready: ResultReceiver? = null
    private val abandon = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val callback = intent.getParcelableExtra<ResultReceiver>(EXTRA_READY)
        if (callback == null) {
            finish()
            return
        }
        ready = callback
        setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState) {
                WireTheme {
                    SettingUpWireScreenContent(topBarTitleResId = R.string.restart_activity_progress)
                }
            }
        }
        handler.postDelayed(abandon, ACTIVITY_TIMEOUT_MS)
        lifecycleScope.launch {
            RestartService.mainProcessExited.first { it }
            handler.removeCallbacks(abandon)
            if (hasWindowFocus() && !isFinishing) openWire()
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

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_READY = "restart_activity_ready"
        private const val READY_TIMEOUT_MS = 1_500L
        private const val ACTIVITY_TIMEOUT_MS = 5_000L

        internal suspend fun show(context: Context): Boolean {
            val ready = CompletableDeferred<Unit>()
            val intent = Intent(context, RestartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_READY, RestartService.resultReceiver { ready.complete(Unit) })
            return try {
                context.startActivity(intent)
                withTimeoutOrNull(READY_TIMEOUT_MS) { ready.await() } != null
            } catch (exception: ActivityNotFoundException) {
                appLogger.w("RestartActivity could not be opened", exception)
                false
            } catch (exception: SecurityException) {
                appLogger.w("RestartActivity launch denied", exception)
                false
            } finally {
                ready.cancel()
            }
        }
    }
}
