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
package com.wire.android.workmanager

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class DeferredWorkerFactoryTest {

    @Test
    fun givenDeferredFactory_whenNoWorkerStarted_thenRealFactoryIsNotCreated() {
        DeferredWorkerFactory { error("The real factory must not be created yet") }
    }

    @Test
    fun givenDeferredFactory_whenWorkersStart_thenRealFactoryIsCreatedOnceAndCreatesThem() {
        val context = mockk<Context>()
        val parameters = mockk<WorkerParameters>()
        val worker = mockk<ListenableWorker>()
        val realFactory = mockk<WorkerFactory> {
            every { createWorker(context, WORKER_CLASS, parameters) } returns worker
        }
        var createdFactories = 0
        val factory = DeferredWorkerFactory {
            createdFactories++
            realFactory
        }

        assertSame(worker, factory.createWorker(context, WORKER_CLASS, parameters))
        assertSame(worker, factory.createWorker(context, WORKER_CLASS, parameters))

        assertEquals(1, createdFactories)
    }

    private companion object {
        const val WORKER_CLASS = "worker"
    }
}
