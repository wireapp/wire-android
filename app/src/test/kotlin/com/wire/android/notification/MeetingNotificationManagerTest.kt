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

package com.wire.android.notification

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.wire.android.framework.TestUser
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.data.id.QualifiedID
import com.wire.kalium.logic.data.meeting.MeetingReminder
import com.wire.kalium.logic.data.notification.LocalNotification
import com.wire.kalium.logic.data.notification.LocalNotificationMessageAuthor
import com.wire.kalium.logic.data.user.UserAvailabilityStatus
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.UserSessionScope
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class MeetingNotificationManagerTest {
    @Test
    fun givenAccount_whenCreatingChannels_thenCreateMeetingsInAccountGroup() {
        val (arrangement, _) = Arrangement().arrange()
        val user = TestUser.SELF_USER
        NotificationChannelsManager(arrangement.context, arrangement.compat).createUserNotificationChannels(listOf(user))
        val channel = arrangement.platform.getNotificationChannel(NotificationConstants.getMeetingsChannelId(user.id))
        assertEquals("Meetings", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(NotificationConstants.getChanelGroupIdForUser(user.id), channel.group)
    }

    @Test
    fun givenDeniedNotificationPermission_whenPosting_thenDoNotBuildOrPostInvitation() = runTest {
        val (arrangement, manager) = Arrangement()
            .withDeniedNotificationPermission()
            .arrange()
        manager.handleNotifications(listOf(invite), user1)
        verify(exactly = 0) { arrangement.builder.build(any(), any()) }
        assertEquals(0, arrangement.platform.activeNotifications.size)
    }

    @Test
    fun givenRepeatedInvitesForTwoAccounts_whenPostingAndLoggingOut_thenKeepAccountsAndOtherNotificationsSeparate() = runTest {
        val (arrangement, manager) = Arrangement()
            .withGrantedNotificationPermission()
            .withBuiltNotifications()
            .withUnrelatedNotification()
            .arrange()
        manager.handleNotifications(listOf(invite), user1)
        assertEquals(2, arrangement.platform.activeNotifications.size)
        manager.handleNotifications(listOf(invite), user1)
        assertEquals(2, arrangement.platform.activeNotifications.size)
        manager.handleNotifications(listOf(invite), user2)
        assertEquals(3, arrangement.platform.activeNotifications.size)
        manager.hideAllNotificationsForUser(user1)
        assertEquals(2, arrangement.platform.activeNotifications.size)
        manager.hideAllNotifications()
        assertEquals("unrelated", arrangement.platform.activeNotifications.single().tag)
    }

    @Test
    fun givenDifferentEventsForOneMeeting_whenPosting_thenKeepEachEventAndUpdateRedelivery() = runTest {
        val (arrangement, manager) = Arrangement()
            .withGrantedNotificationPermission()
            .withBuiltNotifications()
            .arrange()
        val firstEvent = invite.copy(eventId = "Aa")
        val secondEvent = invite.copy(eventId = "BB")

        manager.handleNotifications(listOf(firstEvent, secondEvent, firstEvent), user1)

        val notifications = arrangement.platform.activeNotifications
        assertEquals(2, notifications.size)
        assertEquals(setOf(NotificationIds.MEETING_NOTIFICATION_ID.ordinal), notifications.map { it.id }.toSet())
        assertEquals(
            setOf(firstEvent, secondEvent).map {
                NotificationConstants.getMeetingTag(user1, it.meetingId.toString(), it.eventId)
            }.toSet(),
            notifications.map { it.tag }.toSet()
        )
        manager.hideAllNotificationsForUser(user1)
        assertEquals(0, arrangement.platform.activeNotifications.size)
    }

    @Test
    fun givenReminder_whenPosting_thenUseMeetingNotificationIdentityAndCleanup() = runTest {
        val (arrangement, manager) = Arrangement()
            .withGrantedNotificationPermission()
            .withBuiltNotifications()
            .arrange()
        val reminder = MeetingReminder(
            occurrenceId = "occurrence",
            meetingId = invite.meetingId,
            title = invite.meetingTitle,
            startTime = invite.startTime,
            conversationId = invite.conversationId,
        )

        manager.showReminder(reminder, user1)

        val posted = arrangement.platform.activeNotifications.single()
        assertEquals(NotificationIds.MEETING_NOTIFICATION_ID.ordinal, posted.id)
        assertEquals(
            NotificationConstants.getMeetingTag(user1, invite.meetingId.toString(), "occurrence_10mins_before_reminder"),
            posted.tag,
        )
        manager.hideAllNotificationsForUser(user1)
        assertEquals(0, arrangement.platform.activeNotifications.size)
    }

    @Test
    fun givenDeniedNotificationPermission_whenPostingReminder_thenDoNotBuildOrPost() = runTest {
        val (arrangement, manager) = Arrangement()
            .withDeniedNotificationPermission()
            .arrange()
        manager.showReminder(
            MeetingReminder("occurrence", invite.meetingId, invite.conversationId, invite.meetingTitle, invite.startTime),
            user1,
        )
        verify(exactly = 0) { arrangement.builder.buildReminder(any(), any()) }
        assertEquals(0, arrangement.platform.activeNotifications.size)
    }

    @Test
    fun givenAwayAccount_whenPostingEventsAndReminders_thenSuppressOnlyThatAccount() = runTest {
        assertNotificationsForAccountStatus(UserAvailabilityStatus.AWAY, suppressed = true)
    }

    @Test
    fun givenBusyAccount_whenPostingEventsAndReminders_thenNotifyBothAccounts() = runTest {
        assertNotificationsForAccountStatus(UserAvailabilityStatus.BUSY, suppressed = false)
    }

    private suspend fun assertNotificationsForAccountStatus(status: UserAvailabilityStatus, suppressed: Boolean) {
        val (arrangement, manager) = Arrangement()
            .withGrantedNotificationPermission()
            .withBuiltNotifications()
            .withStatus(user1, status)
            .arrange()
        val reminder = MeetingReminder("occurrence", invite.meetingId, invite.conversationId, invite.meetingTitle, invite.startTime)

        val events = listOf(
            invite,
            LocalNotification.Meeting.Update(
                "update",
                invite.meetingId,
                invite.conversationId,
                invite.meetingTitle,
                invite.author,
                invite.time,
                invite.startTime,
                invite.endTime,
            ),
            LocalNotification.Meeting.Cancel(
                "cancel",
                invite.meetingId,
                invite.conversationId,
                invite.meetingTitle,
                invite.author,
                invite.time,
            ),
        )
        manager.handleNotifications(events, user1)
        manager.showReminder(reminder, user1)

        verify(exactly = if (suppressed) 0 else events.size) { arrangement.builder.build(any(), any()) }
        verify(exactly = if (suppressed) 0 else 1) { arrangement.builder.buildReminder(any(), any()) }
        assertEquals(if (suppressed) 0 else 4, arrangement.platform.activeNotifications.size)

        manager.handleNotifications(events, user2)
        manager.showReminder(reminder, user2)
        assertEquals(if (suppressed) 4 else 8, arrangement.platform.activeNotifications.size)
    }

    @Test
    fun givenStatusChanges_whenPostingEventsAndReminders_thenCheckCurrentStatus() = runTest {
        val (arrangement, manager) = Arrangement()
            .withGrantedNotificationPermission()
            .withBuiltNotifications()
            .arrange()
        val reminder = MeetingReminder("occurrence", invite.meetingId, invite.conversationId, invite.meetingTitle, invite.startTime)
        val expectedNotificationCounts = listOf(
            UserAvailabilityStatus.AVAILABLE to 2,
            UserAvailabilityStatus.AWAY to 0,
            UserAvailabilityStatus.BUSY to 2,
            UserAvailabilityStatus.NONE to 2,
        )
        for ((status, expectedCount) in expectedNotificationCounts) {
            arrangement.withStatus(user1, status)
            manager.handleNotifications(listOf(invite), user1)
            manager.showReminder(reminder, user1)
            assertEquals(expectedCount, arrangement.platform.activeNotifications.size)
            manager.hideAllNotificationsForUser(user1)
        }
    }

    private class Arrangement {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val platform = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val compat = NotificationManagerCompat.from(context)
        val builder = mockk<MeetingNotificationBuilder>()
        private val coreLogic = mockk<CoreLogic>()

        init {
            every { coreLogic.getSessionScope(any()) } returns mockk<UserSessionScope>(relaxed = true).also { session ->
                coEvery { session.users.observeSelfUser() } returns flowOf(TestUser.SELF_USER)
            }
        }

        fun withStatus(userId: UserId, status: UserAvailabilityStatus) = apply {
            val session = mockk<UserSessionScope>(relaxed = true)
            every { coreLogic.getSessionScope(userId) } returns session
            coEvery { session.users.observeSelfUser() } returns flowOf(TestUser.SELF_USER.copy(availabilityStatus = status))
        }

        fun withGrantedNotificationPermission() = apply {
            org.robolectric.Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        fun withDeniedNotificationPermission() = apply {
            org.robolectric.Shadows.shadowOf(context).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        fun withBuiltNotifications() = apply {
            every { builder.build(any(), any()) } answers {
                NotificationCompat.Builder(context, NotificationConstants.getMeetingsChannelId(secondArg()))
                    .setGroup(NotificationConstants.getMeetingsGroupKey(secondArg()))
                    .build()
            }
            every { builder.buildReminder(any(), any()) } answers {
                NotificationCompat.Builder(context, NotificationConstants.getMeetingsChannelId(secondArg()))
                    .setGroup(NotificationConstants.getMeetingsGroupKey(secondArg()))
                    .build()
            }
        }
        fun withUnrelatedNotification() = apply {
            compat.notify("unrelated", 1, Notification())
        }
        fun arrange() = this to MeetingNotificationManager(context, platform, compat, builder, coreLogic)
    }

    private val user1 = QualifiedID("first", "example.com")
    private val user2 = QualifiedID("second", "example.com")
    private val invite = LocalNotification.Meeting.Invite(
        "event",
        QualifiedID("meeting", "example.com"),
        QualifiedID("conversation", "example.com"),
        "Planning",
        LocalNotificationMessageAuthor("Alice", null),
        Instant.fromEpochMilliseconds(1234),
        Instant.parse("2022-08-03T09:00:00Z"),
        Instant.parse("2022-08-04T04:45:00Z"),
    )
}
