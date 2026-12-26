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
package com.wire.android.ui.home.conversations.messagelist

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.wire.android.R
import com.wire.android.mapper.writingDelayLabel
import com.wire.android.ui.WireTestTheme
import com.wire.android.ui.home.conversations.info.ConversationDetailsData
import com.wire.android.ui.home.conversations.messages.item.MessageClickActions
import com.wire.android.ui.home.conversations.messages.item.RegularMessageItem
import com.wire.android.ui.home.conversations.mock.mockMessageWithText
import com.wire.android.util.DateAndTimeParsers
import com.wire.android.util.ui.UIText
import com.wire.kalium.logic.data.conversation.ClientId
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.message.Message
import com.wire.kalium.logic.data.message.MessageContent
import com.wire.kalium.logic.data.user.UserId
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinInstant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MessageWritingDelayLayoutTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun groupedBubbleShowsWritingDelayNextToTimestamp() = assertInline(grouped = true)

    @Test
    fun ungroupedBubbleShowsWritingDelayNextToTimestamp() = assertInline(grouped = false)

    @Test
    fun writingDateUsesTheLocalesMonthAndDayOrderWhenSendingCrossesLocalMidnight() {
        val writtenAt = Instant.parse("2026-11-17T07:50:00Z")
        val sentAt = writtenAt + 20.minutes
        val zone = ZoneId.of("America/Los_Angeles")
        val usTimestamp = DateAndTimeParsers.formatMessageTimestamp(writtenAt, sentAt, Locale.US, zone)
        val germanTimestamp = DateAndTimeParsers.formatMessageTimestamp(writtenAt, sentAt, Locale.GERMANY, zone)

        assertEquals("Nov 16", usTimestamp.date)
        assertEquals("11:50 PM", usTimestamp.time.replace('\u202F', ' '))
        assertEquals("16. Nov.", germanTimestamp.date?.replace('\u00A0', ' '))
        assertEquals("23:50", germanTimestamp.time)
    }

    private fun assertInline(grouped: Boolean) {
        val writingDelayLabel = delayedMessage.writingDelayLabel() as UIText.StringResource
        assertEquals(R.string.message_written_at_date_and_time, writingDelayLabel.resId)
        val label = writingDelayLabel.asString(rule.activity.resources)
        val message = mockMessageWithText.copy(writingDelayLabel = writingDelayLabel)
        rule.setContent {
            WireTestTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    RegularMessageItem(
                        clickActions = MessageClickActions.Content(),
                        message = message,
                        conversationDetailsData = ConversationDetailsData.None(null),
                        showAuthor = !grouped,
                        useSmallBottomPadding = grouped,
                    )
                }
            }
        }

        val timestamp = rule.onNodeWithText(message.header.messageTime.formattedDate, useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val writingDelay = rule.onNodeWithText(label, useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(timestamp.center.y, writingDelay.center.y, 1f)
    }

    private val writtenAt = LocalDate.of(2026, 11, 16).atTime(23, 50)
        .atZone(ZoneId.systemDefault()).toInstant().toKotlinInstant()
    private val delayedMessage = Message.Regular(
        id = "delayed-message",
        content = MessageContent.Text("Delayed message"),
        conversationId = ConversationId("conversation", "example.com"),
        date = writtenAt + 20.minutes,
        senderUserId = UserId("sender", "example.com"),
        status = Message.Status.Sent,
        isSelfMessage = true,
        senderClientId = ClientId("client"),
        editStatus = Message.EditStatus.NotEdited,
        clientCreatedAtMillis = writtenAt.toEpochMilliseconds(),
    )
}
