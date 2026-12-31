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
package com.wire.android.feature.meetings.ui.create

import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class NewMeetingDatePickerTest {

    @Test
    fun givenZonesWestAndEastOfUtc_whenPickingADay_thenOnlyThatDayChanges() {
        val pickedDays = mapOf("America/New_York" to "2050-01-09T00:00:00Z", "Pacific/Auckland" to "2050-01-10T00:00:00Z")
        val start = Instant.parse("2050-01-09T20:30:00Z")
        pickedDays.forEach { (zone, localDay) ->
            val timeZone = TimeZone.of(zone)
            val localDayMillis = Instant.parse(localDay).toEpochMilliseconds()

            assertEquals(localDayMillis, start.toDatePickerMillis(timeZone), zone)
            assertEquals(start + 1.days, start.withPickedDay(localDayMillis + 1.days.inWholeMilliseconds, timeZone), zone)
        }
    }
}
