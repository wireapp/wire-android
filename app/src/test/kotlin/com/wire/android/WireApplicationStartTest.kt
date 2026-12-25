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

import android.content.Context
import androidx.work.WorkManager
import com.wire.android.di.metro.WireApplicationGraph
import com.wire.android.services.ServicesManager
import com.wire.kalium.logic.featureFlags.KaliumConfigs
import dev.zacsweers.metro.createGraphFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class WireApplicationStartTest {

    @AfterEach
    fun tearDown() = unmockkObject(WorkManager.Companion)

    @Test
    fun givenGraphCannotBeCreatedYet_whenReadingWorkManagerConfiguration_thenGraphIsNotRequired() {
        val application = WireApplication()

        assertNotNull(application.workManagerConfiguration.workerFactory)
    }

    @Test
    fun givenApplicationGraph_whenInjectingApplication_thenServicesManagerIsAlreadyCreated() {
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any()) } returns mockk()
        val graph = createGraphFactory<WireApplicationGraph.Factory>().create(
            context = mockk<Context>(relaxed = true) { every { getSystemService(any<String>()) } returns null },
            kaliumConfigs = KaliumConfigs(),
            coreLogic = mockk(relaxed = true),
            globalScope = mockk(relaxed = true),
            sessions = mockk(relaxed = true),
        )
        val application = WireApplication()

        graph.inject(application)

        assertInstanceOf(ServicesManager::class.java, application.servicesManager)
    }
}
