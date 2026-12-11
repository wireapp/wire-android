/*
 * Wire
 * Copyright (C) 2025 Wire Swiss GmbH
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
package com.wire.android.tests.core.pages

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.wire.android.tests.support.UiAutomatorSetup
import org.junit.Assert
import uiautomatorutils.UiSelectorParams
import uiautomatorutils.UiWaitUtils
import uiautomatorutils.UiWaitUtils.MEDIUM_TIMEOUT
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val NOTIFICATION_APPEARANCE_TIMEOUT_MS = 3_000L

class NotificationsPage(private val device: UiDevice) {
    private val incomingCallNotification = UiSelectorParams(textMatches = ".*(Calling|calling|Incoming call).*")
    private val incomingGroupCall = UiSelectorParams(text = "is calling…")
    private val acceptCallButton = UiSelectorParams(description = "Accept call")
    private val ongoingCallNotification = UiSelectorParams(textContains = "Ongoing call")
    private val websocketServiceNotification = UiSelectorParams(textContains = "service is running")
    private val pendingMessagesChannel = "com.wire.android.pending_messages_synchronization"

    fun waitUntilNotificationPopUpGone(timeout: Duration = MEDIUM_TIMEOUT) {
        val replyButton = By.text("Reply")

        device.wait(Until.hasObject(replyButton), NOTIFICATION_APPEARANCE_TIMEOUT_MS)

        if (device.hasObject(replyButton)) {
            UiWaitUtils.waitUntilGoneOrThrow(
                selector = replyButton,
                timeout = timeout,
                errorMessage = "Notification pop-up with 'Reply' did not disappear within ${timeout.inWholeMilliseconds} ms"
            )
        }
    }

    fun openNotificationCenter(): NotificationsPage {
        Assert.assertTrue("Notification center did not open.", device.openNotification())
        return this
    }

    fun closeNotificationCenter(): NotificationsPage {
        device.pressBack()
        return this
    }

    fun assertWebsocketServiceNotificationVisible(): NotificationsPage {
        UiWaitUtils.waitElement(websocketServiceNotification)
        return this
    }

    fun assertWaitingForConnectionNotificationPosted(): NotificationsPage {
        // Wire posts this after the initial send attempt times out.
        assertPendingMessagesNotificationPosted("Waiting for connection", 60.seconds)
        return this
    }

    fun waitUntilWaitingForConnectionPopUpDisappears(): NotificationsPage {
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = By.text("Waiting for connection"),
            timeout = MEDIUM_TIMEOUT,
            errorMessage = "The Waiting for connection pop-up is still visible."
        )
        return this
    }

    fun assertSendingMessagesNotificationPosted(): NotificationsPage {
        assertPendingMessagesNotificationPosted("Sending messages", MEDIUM_TIMEOUT)
        return this
    }

    private fun assertPendingMessagesNotificationPosted(text: String, timeout: Duration) {
        val posted = UiWaitUtils.retryUntilTimeout(timeout) {
            // Android can post a notification without showing a heads-up banner.
            device.executeShellCommand("dumpsys notification --noredact")
                .substringAfter("  Notification List:\n", "")
                .lineSequence()
                .takeWhile { it.isBlank() || it.startsWith("    ") }
                .joinToString("\n")
                .split("    NotificationRecord(")
                .any { record ->
                    val header = record.lineSequence().first()
                    header.contains("pkg=${UiAutomatorSetup.appPackage} ") &&
                        header.contains("channel=$pendingMessagesChannel ") &&
                        record.lineSequence().any { it.trim() == "android.text=String ($text)" }
                }
        }
        Assert.assertTrue("Wire did not post the '$text' notification.", posted)
    }

    fun assertGroupMessageNotificationVisible(
        message: String,
        senderName: String,
        groupName: String
    ): NotificationsPage {
        listOf(message, senderName, groupName).forEach { expectedText ->
            UiWaitUtils.waitElement(
                UiSelectorParams(textContains = expectedText),
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
        }
        return this
    }

    fun assertOneOnOneMessageNotificationVisible(
        message: String,
        senderName: String
    ): NotificationsPage {
        listOf(message, senderName).forEach { expectedText ->
            UiWaitUtils.waitElement(
                UiSelectorParams(textContains = expectedText),
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
        }
        return this
    }

    fun tapMessageNotification(message: String): NotificationsPage {
        UiWaitUtils.waitElement(UiSelectorParams(text = message)).click()
        return this
    }

    fun iSeeOneOnOneIncomingCallNotification(userName: String): NotificationsPage {
        UiWaitUtils.waitElement(
            UiSelectorParams(textContains = userName),
            timeout = UiWaitUtils.MEDIUM_TIMEOUT
        )
        UiWaitUtils.waitElement(
            incomingCallNotification,
            timeout = UiWaitUtils.MEDIUM_TIMEOUT
        )
        return this
    }

    fun iSeeIncomingGroupCallNotification(groupName: String): NotificationsPage {
        UiWaitUtils.waitElement(
            UiSelectorParams(textContains = groupName),
            timeout = UiWaitUtils.MEDIUM_TIMEOUT
        )
        UiWaitUtils.waitElement(
            incomingCallNotification,
            timeout = UiWaitUtils.MEDIUM_TIMEOUT
        )
        return this
    }

    fun iSeeIncomingGroupCall(groupName: String): NotificationsPage {
        try {
            UiWaitUtils.waitElement(
                UiSelectorParams(text = groupName),
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
            UiWaitUtils.waitElement(
                incomingGroupCall,
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
        } catch (_: AssertionError) {
            Assert.assertTrue("Notification center did not open.", device.openNotification())
            UiWaitUtils.waitElement(
                UiSelectorParams(textContains = groupName),
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
            UiWaitUtils.waitElement(
                incomingCallNotification,
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            ).click()
            UiWaitUtils.waitElement(
                acceptCallButton,
                timeout = UiWaitUtils.MEDIUM_TIMEOUT
            )
        }
        return this
    }

    fun assertOngoingGroupCallNotificationVisible(groupName: String): NotificationsPage {
        UiWaitUtils.waitElement(ongoingCallNotification)
        UiWaitUtils.waitElement(UiSelectorParams(textContains = groupName))
        return this
    }

    fun iOpenCallNotificationToBringCallToForeground(): NotificationsPage {
        Assert.assertTrue("Notification center did not open.", device.openNotification())
        UiWaitUtils.waitElement(
            incomingCallNotification,
            timeout = UiWaitUtils.MEDIUM_TIMEOUT
        ).click()
        return this
    }

    fun assertMessageNotVisibleInNotificationCenter(
        message: String,
        timeout: Duration = UiWaitUtils.SHORT_TIMEOUT
    ): NotificationsPage {
        val messageAppeared = UiWaitUtils.retryUntilTimeout(
            timeout = timeout,
            pollingInterval = UiWaitUtils.POLLING_DEFAULT
        ) {
            device.hasObject(By.text(message))
        }
        Assert.assertFalse("Message '$message' is visible in notification center.", messageAppeared)
        return this
    }

    fun waitUntilMessageNotificationGone(
        message: String,
        timeout: Duration = UiWaitUtils.MEDIUM_TIMEOUT
    ): NotificationsPage {
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = By.text(message),
            timeout = timeout,
            errorMessage = "Message '$message' is still visible in notification center."
        )
        return this
    }
}
