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
package com.wire.android.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Map implementation that removes entries after a delay. Not thread-safe.
 */
class ExpiringMap<K, V>(
    private val scope: CoroutineScope,
    private val expirationMs: Long,
    private val delegate: MutableMap<K, V>,
    private val onEntryExpired: ((key: K, value: V?) -> Unit)? = null,
    private val currentTime: () -> Long = { System.currentTimeMillis() },
) : MutableMap<K, V> by delegate {

    private val timestamps: MutableMap<K, Long> = ConcurrentHashMap<K, Long>()
    private var cleanupJob: Job? = null

    fun putWithExpireAt(key: K, value: V, expireAt: Long): V? {
        return delegate.put(key, value).also {
            timestamps[key] = expireAt
            scheduleCleanup()
        }
    }

    fun putWithExpireIn(key: K, value: V, expireInMs: Long): V? {
        return delegate.put(key, value).also {
            timestamps[key] = currentTime() + expireInMs
            scheduleCleanup()
        }
    }

    fun putNonExpiring(key: K, value: V): V? {
        return delegate.put(key, value)
    }

    override fun put(key: K, value: V): V? {
        return delegate.put(key, value).also {
            timestamps[key] = currentTime() + expirationMs
            scheduleCleanup()
        }
    }

    override fun remove(key: K): V? {
        return delegate.remove(key).also {
            timestamps.remove(key)
            scheduleCleanup()
        }
    }

    private fun scheduleCleanup() {
        cleanupJob?.cancel()
        timestamps.values.minOrNull()?.let { nextExpiration ->
            val delayToNext = nextExpiration - currentTime()
            cleanupJob = scope.launch {
                delay(delayToNext)
                removeAllExpired()
            }
        }
    }

    private fun removeAllExpired() {
        val now = currentTime()
        timestamps.entries.forEach { (key, expiration) ->
            if (expiration <= now) {
                val value = delegate.remove(key)
                onEntryExpired?.invoke(key, value)
            }
        }
        timestamps.entries.removeAll { it.value <= now }
        scheduleCleanup()
    }
}
