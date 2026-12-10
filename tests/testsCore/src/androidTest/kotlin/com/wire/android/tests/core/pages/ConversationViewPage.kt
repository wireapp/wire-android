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

import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import junit.framework.TestCase.assertFalse
import org.junit.Assert
import uiautomatorutils.UiSelectorParams
import uiautomatorutils.UiWaitUtils
import uiautomatorutils.UiWaitUtils.findElementOrNull
import uiautomatorutils.UiWaitUtils.toBySelector
import uiautomatorutils.UiWaitUtils.waitElement
import util.qrCodeInScreenArea
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.test.DefaultAsserter.assertTrue
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Suppress("LargeClass")
data class ConversationViewPage(private val device: UiDevice) {
    private val fileSavedToastPrefix = "The file "
    private val fileSavedToastMessage = "was saved successfully to the Downloads folder"

    private fun displayedUserName(userName: String) = UiSelectorParams(text = userName)
    private val typeMessageField = UiSelectorParams(description = " Type a message")
    private val sentQRImage = UiSelectorParams(description = "Image message")
    private val guestLink = UiSelectorParams(textContains = "conversation-join")

    private val sharedLocationContainer = UiSelectorParams(description = "Location item")
    private val attachNewFileButton = UiSelectorParams(description = "Add attachment")
    private val audioSeekBar = UiSelectorParams(className = "android.widget.SeekBar")
    private val audioInitialTime = UiSelectorParams(text = "00:00")
    private val playAudioButton = UiSelectorParams(description = "Play audio")
    private val recordAudioButton = UiSelectorParams(description = "Record Audio")
    private val stopRecordingAudioButton = UiSelectorParams(description = "Stop Recording Audio")
    private val sendAudioRecordingButton = UiSelectorParams(description = "Send Audio Message")
    private val closeAudioRecordingButton = UiSelectorParams(description = "Close")
    private val discardAudioDialog = UiSelectorParams(text = "Discard Audio Message?")
    private val discardAudioButton = UiSelectorParams(text = "Discard")
    private val audioTimePattern = Pattern.compile("\\d{2}:\\d{2}")
    private val applyAudioFilterCheckboxIndex = 0

    private val startCallButton = UiSelectorParams(description = "Start audio call")
    private val pauseAudioButton = UiSelectorParams(description = "Pause audio")
    private val downloadButton = UiSelectorParams(text = "Download")

    private val modalTextLocator = UiSelectorParams(textContains = "save it to your device")

    private val saveButton = UiSelectorParams(text = "Save")

    private val openButton = UiSelectorParams(text = "Open")
    private val cancelButton = UiSelectorParams(text = "Cancel")
    private val verifiedProteusConversation =
        UiSelectorParams(description = "All of all participants are verified (Proteus)")
    private val conversationNoLongerVerifiedAlert = UiSelectorParams(text = "Conversation no longer verified")
    private val sendAnywayButton = UiSelectorParams(text = "Send Anyway")

    private val downloadButtonOnVideoFile = UiSelectorParams(text = "Tap to download")

    private val messageInputField = UiSelectorParams(className = "android.widget.EditText")
    private val anyTextMessage = UiSelectorParams(className = "android.widget.TextView")
    private val conversationMessages = UiSelectorParams(description = "Conversation messages. Press Enter to navigate messages.")

    private fun userInMentionList(userName: String): UiObject2 {
        var user: UiObject2? = null
        val visible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            user = device.findObject(By.clazz("android.widget.Button").descStartsWith("$userName,"))
                ?: device.findObject(
                    By.clickable(true).hasChild(By.text(userName)).hasChild(By.textStartsWith("@"))
                )
            user?.visibleBounds?.isEmpty == false
        }
        if (!visible) {
            throw AssertionError("User '$userName' is not visible in the mention list.")
        }
        return requireNotNull(user)
    }

    private fun conversationDetails1On1(userName: String) = UiSelectorParams(
        className = "android.widget.TextView",
        text = userName
    )
    private fun conversationDetailsGroup(userName: String) = UiSelectorParams(text = userName)

    private val sendButton = UiSelectorParams(description = "Send")

    private val backButton = UiSelectorParams(description = "Go back to conversation list")

    private val conversationOptionsButton = UiSelectorParams(description = "Open conversation options")
    private val closeConversationDetailsButton = By.desc("Close conversation details")
    private val messageDetailsOption = UiSelectorParams(description = "Open Message Details")
    private val replyOption = UiSelectorParams(description = "Reply to the message")
    private val cancelReplyButton = UiSelectorParams(description = "Cancel message reply")
    private val copyMessageOption = UiSelectorParams(description = "Copy the message")
    private val editMessageOption = UiSelectorParams(description = "Edit the message")
    private val deleteMessageOption = UiSelectorParams(description = "Delete the message")
    private val deleteForMeButton = UiSelectorParams(text = "Delete for Me")
    private val deleteForEveryoneButton = UiSelectorParams(text = "Delete for Everyone")
    private val retryButton = UiSelectorParams(text = "Retry")
    private fun pollMessage(message: String) = UiSelectorParams(textContains = message)
    private fun pollButton(buttonName: String) = UiSelectorParams(text = buttonName)
    private val deleteForMeConfirmationText = UiSelectorParams(text = "Delete this Message for yourself?")
    private val deletedMessageLabel = UiSelectorParams(text = "Deleted message")
    private val imageContextMenuButton = UiSelectorParams(description = "More options")
    private val deleteImageOption = UiSelectorParams(text = "Delete")

    private val selfDeleteTimerButton = UiSelectorParams(description = "Set timer for self-deleting messages")

    private val selfDeletingMessageLabel = UiSelectorParams(description = " Self-deleting message")
    private val pingButton = UiSelectorParams(description = "Ping")
    private val pingButtonOnModal = UiSelectorParams(text = "Ping")
    private val guestsAndAppsBanner = UiSelectorParams(textContains = "Guests and apps are present")
    private val topOfConversationViewPageMessage = UiSelectorParams(textContains = "You made it to the top")

    private val mlsUpgradeMessageSelectors = listOf(
        UiSelectorParams(textContains = "This conversation now uses the new Messaging"),
        UiSelectorParams(textContains = "Layer Security (MLS) protocol"),
        UiSelectorParams(textContains = "latest version of Wire on your devices")
    )

    private fun selfDeleteOption(label: String): UiSelectorParams {
        return UiSelectorParams(text = label, className = "android.widget.TextView")
    }

    private fun sharingOption(label: String): List<UiSelectorParams> = listOf(
        UiSelectorParams(description = label),
        UiSelectorParams(text = label)
    )

    private fun fileWithName(name: String): UiSelectorParams {
        return UiSelectorParams(text = name)
    }

    private fun assertElementNotVisible(params: UiSelectorParams, description: String, timeoutSeconds: Int = 5) {
        val notVisible = UiWaitUtils.retryUntilTimeout(
            timeout = timeoutSeconds.seconds,
            pollingInterval = UiWaitUtils.POLLING_SLOW
        ) {
            findElementOrNull(params) == null
        }
        if (!notVisible) {
            throw AssertionError("Expected $description to be absent, but it was found within ${timeoutSeconds}s.")
        }
    }

    fun assertConversationIsVisibleWithTeamMember(userName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(displayedUserName(userName))
        } catch (e: AssertionError) {
            throw AssertionError("Team member name '$userName' is not visible in conversation view", e)
        }
        return this
    }

    fun assertConversationIsVisibleWithUser(userName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(displayedUserName(userName))
        } catch (e: AssertionError) {
            throw AssertionError("User '$userName' is not visible in conversation view", e)
        }
        return this
    }

    fun assertConversationIsVisibleWithTeamOwner(userName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(displayedUserName(userName))
        } catch (e: AssertionError) {
            throw AssertionError("Team owner name '$userName' is not visible in conversation view", e)
        }
        return this
    }

    fun assertAudioMessageIsVisible(): ConversationViewPage {
        val seekBar = UiWaitUtils.waitElement(audioSeekBar)
        Assert.assertTrue("Audio file is not visible", !seekBar.visibleBounds.isEmpty)
        return this
    }

    fun assertAudioMessageNotVisible(): ConversationViewPage {
        assertElementNotVisible(audioSeekBar, "audio file")
        return this
    }

    fun assertAudioTimeStartsAtZero(): ConversationViewPage {
        val timeAtZero = UiWaitUtils.waitElement(audioInitialTime)
        assertTrue("Expected audio to start at 00:00", !timeAtZero.visibleBounds.isEmpty)
        return this
    }

    fun assertAudioTimeIsNotZeroAnymore(): ConversationViewPage {
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = By.text("00:00"),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Audio time is still at 00:00, expected it to have changed"
        )
        return this
    }

    fun clickPlayButtonOnAudioMessage(index: Int = 0): ConversationViewPage {
        UiWaitUtils.waitElement(playAudioButton)
        val button = audioControls(playAudioButton).getOrNull(index)
        requireNotNull(button) { "Play button with description 'Play audio' not found" }
        button.click()
        return this
    }

    fun clickPauseButtonOnAudioMessage(): ConversationViewPage {
        val button = UiWaitUtils.waitElement(pauseAudioButton)
        requireNotNull(button) { "Pause button with description 'Pause audio' not found" }
        button.click()
        return this
    }

    fun tapRecordAudioButton(): ConversationViewPage {
        UiWaitUtils.waitElement(recordAudioButton).click()
        return this
    }

    fun tapStopRecordingAudioButton(): ConversationViewPage {
        UiWaitUtils.waitElement(stopRecordingAudioButton).click()
        return this
    }

    fun assertAudioMessageWasRecorded(): ConversationViewPage {
        val seekBar = UiWaitUtils.waitElement(audioSeekBar)
        assertTrue("Audio message was not recorded.", !seekBar.visibleBounds.isEmpty)
        return this
    }

    fun sendRecordedAudioMessage(): ConversationViewPage {
        UiWaitUtils.waitElement(sendAudioRecordingButton).click()
        return this
    }

    fun waitForRecordingTime(time: String): ConversationViewPage {
        UiWaitUtils.waitElement(stopRecordingAudioButton)
        assertTrue(
            "Recording timer did not reach at least $time",
            UiWaitUtils.retryUntilTimeout(UiWaitUtils.VERY_LONG_TIMEOUT) {
                findElementOrNull(stopRecordingAudioButton) != null && recordingTimeHasReached(time)
            }
        )
        return this
    }

    private fun recordingTimeHasReached(time: String): Boolean {
        return audioRecordingPanel().findObjects(By.text(audioTimePattern)).any { timer ->
            audioTimeInSeconds(timer.text) >= audioTimeInSeconds(time)
        }
    }

    fun stopRecordingAndImmediatelyDiscard(): ConversationViewPage {
        val stop = UiWaitUtils.waitElement(stopRecordingAudioButton).visibleCenter
        val close = UiWaitUtils.waitElement(closeAudioRecordingButton).visibleCenter
        val configurator = Configurator.getInstance()
        val idleTimeout = configurator.waitForIdleTimeout
        try {
            // Idle waits can let encoding finish before Discard; restore the normal setting afterward.
            configurator.waitForIdleTimeout = 0
            device.click(stop.x, stop.y)
            device.click(close.x, close.y)
            assertTrue(
                "Discard confirmation did not appear",
                UiWaitUtils.retryUntilTimeout(UiWaitUtils.SHORT_TIMEOUT, UiWaitUtils.POLLING_FAST) {
                    val discard = findElementOrNull(discardAudioButton) ?: return@retryUntilTimeout false
                    discard.click()
                    true
                }
            )
        } finally {
            configurator.waitForIdleTimeout = idleTimeout
        }
        UiWaitUtils.waitElement(attachNewFileButton)
        return this
    }

    fun assertRecordingContinuesUntil(time: String): ConversationViewPage {
        UiWaitUtils.waitElement(stopRecordingAudioButton)
        assertTrue(
            "Recording timer did not reach $time",
            UiWaitUtils.retryUntilTimeout(UiWaitUtils.VERY_LONG_TIMEOUT) {
                assertTrue("Active recording was replaced by a preview", findElementOrNull(sendAudioRecordingButton) == null)
                assertTrue("Recording stopped before $time", findElementOrNull(stopRecordingAudioButton) != null)
                recordingTimeHasReached(time)
            }
        )
        return this
    }

    fun dismissAudioPanelWithAndroidBack(): ConversationViewPage {
        device.pressBack()
        UiWaitUtils.waitElement(attachNewFileButton)
        return this
    }

    fun closeAudioRecording(): ConversationViewPage {
        UiWaitUtils.waitElement(closeAudioRecordingButton).click()
        UiWaitUtils.waitElement(discardAudioDialog)
        return this
    }

    fun confirmDiscardAudioRecording(): ConversationViewPage {
        UiWaitUtils.waitElement(discardAudioButton).click()
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = sendAudioRecordingButton.toBySelector(),
            errorMessage = "Discarded audio preview is still open"
        )
        UiWaitUtils.waitElement(attachNewFileButton)
        return this
    }

    fun assertAudioDurationBetween(minimumSeconds: Long, maximumSeconds: Long): ConversationViewPage {
        val duration = recordedAudioDuration()
        assertTrue(
            "Expected draft duration between $minimumSeconds and $maximumSeconds seconds, but found $duration",
            audioTimeInSeconds(duration) in minimumSeconds..maximumSeconds
        )
        return this
    }

    fun assertAudioRecordingReadyToSend(): ConversationViewPage {
        UiWaitUtils.waitElement(sendAudioRecordingButton)
        return this
    }

    fun recordedAudioDuration(index: Int = 0): String {
        val times = audioMessageTimes(index)
        val duration = requireNotNull(times.getOrNull(1)?.text) { "Audio duration is not visible" }
        assertTrue("Recorded audio duration is zero", duration != "00:00")
        return duration
    }

    fun assertSingleAudioMessageWithDuration(duration: String): ConversationViewPage {
        UiWaitUtils.waitElement(audioSeekBar)
        assertEquals(1, device.findObjects(audioSeekBar.toBySelector()).size, "Expected exactly one voice note")
        assertAudioMessagesWithDurations(duration)
        return this
    }

    private fun audioRecordingPanel(): UiObject2 {
        val close = requireNotNull(findElementOrNull(closeAudioRecordingButton)) { "Recorder Close button is not visible" }
        return requireNotNull(
            generateSequence(close) { it.parent }.firstOrNull {
                it.hasObject(stopRecordingAudioButton.toBySelector()) || it.hasObject(sendAudioRecordingButton.toBySelector())
            }
        ) { "Audio recorder panel is not accessible" }
    }

    private fun audioControls(selector: UiSelectorParams): List<UiObject2> =
        if (findElementOrNull(sendAudioRecordingButton) != null) {
            audioRecordingPanel().findObjects(selector.toBySelector())
        } else {
            device.findObjects(selector.toBySelector())
        }

    private fun audioMessageContainer(index: Int): UiObject2 {
        UiWaitUtils.waitElement(audioSeekBar)
        val seekBar = requireNotNull(audioControls(audioSeekBar).getOrNull(index)) {
            "Voice note at index $index is not visible"
        }
        return seekBar.parent
    }

    private fun audioMessageTimes(index: Int): List<UiObject2> =
        audioMessageContainer(index).findObjects(By.text(audioTimePattern))

    fun assertAudioMessagesWithDurations(vararg durations: String): ConversationViewPage {
        var actual = emptyList<String>()
        val expected = durations.map(::audioTimeInSeconds).sorted()
        val matches = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            val notes = device.findObjects(audioSeekBar.toBySelector())
            actual = notes.indices.map { recordedAudioDuration(it) }
            // WAV preview and converted M4A durations are measured separately; allow one displayed second.
            actual.size == expected.size && actual.map(::audioTimeInSeconds).sorted().zip(expected).all { (sent, preview) ->
                abs(sent - preview) <= 1
            }
        }
        assertTrue("Expected ${durations.toList()} within one second, but found $actual", matches)
        return this
    }

    private fun audioTimeInSeconds(time: String): Long {
        val (minutes, seconds) = time.split(":").map(String::toLong)
        return TimeUnit.MINUTES.toSeconds(minutes) + seconds
    }

    fun assertAudioPlaybackCompletes(index: Int = 0): ConversationViewPage {
        var furthestPosition = 0L
        val configurator = Configurator.getInstance()
        val idleTimeout = configurator.waitForIdleTimeout
        try {
            // Reuse this note's timer node so full-screen lookups cannot skip its final seconds.
            configurator.waitForIdleTimeout = 0
            val note = audioMessageContainer(index)
            val times = note.findObjects(By.text(audioTimePattern))
            val positionLabel = requireNotNull(times.firstOrNull()) { "Playback timer is not visible" }
            val duration = audioTimeInSeconds(requireNotNull(times.getOrNull(1)?.text))
            assertTrue("Recorded audio duration is zero", duration > 0)
            val completed = UiWaitUtils.retryUntilTimeout((duration + 5).seconds, UiWaitUtils.POLLING_FAST) {
                val position = positionLabel.text
                furthestPosition = maxOf(furthestPosition, audioTimeInSeconds(position))
                furthestPosition > 0 && furthestPosition >= duration - 1 && position == "00:00" &&
                    note.hasObject(playAudioButton.toBySelector()) && !note.hasObject(pauseAudioButton.toBySelector())
            }
            assertTrue(
                "Voice note $index did not complete: reached $furthestPosition of $duration seconds without an end reset",
                completed
            )
        } finally {
            configurator.waitForIdleTimeout = idleTimeout
        }
        return this
    }

    fun setAudioFilterEnabled(enabled: Boolean): ConversationViewPage {
        val checkbox = applyAudioFilterCheckbox()
        if (checkbox.isChecked != enabled) checkbox.click()
        assertEquals(enabled, applyAudioFilterCheckbox().isChecked, "Unexpected Apply audio filter state")
        return this
    }

    fun tapApplyAudioFilterCheckbox(): ConversationViewPage {
        val checkbox = applyAudioFilterCheckbox()
        if (!checkbox.isChecked) {
            checkbox.click()
        }
        return this
    }

    fun assertAudioFilterIsApplied(): ConversationViewPage {
        assertTrue("Audio filter is not applied.", applyAudioFilterCheckbox().isChecked)
        return this
    }

    private fun applyAudioFilterCheckbox() =
        device.findObjects(By.clazz("android.widget.CheckBox")).getOrNull(applyAudioFilterCheckboxIndex)
            ?: throw AssertionError("Apply audio filter checkbox is not visible.")

    fun longPressOnAudioSeekBar(): ConversationViewPage {
        val seekBar = UiWaitUtils.waitElement(audioSeekBar)
        val center = seekBar.visibleCenter
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .swipe(center.x, center.y, center.x, center.y, 120)

        return this
    }

    fun longPressOnMessage(message: String): ConversationViewPage {
        val messageElement = UiWaitUtils.waitElement(UiSelectorParams(text = message))
        val center = messageElement.visibleCenter
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .swipe(center.x, center.y, center.x, center.y, 120)

        return this
    }

    fun tapMessageDetailsOption(): ConversationViewPage {
        UiWaitUtils.waitElement(messageDetailsOption).click()
        return this
    }

    fun assertReplyOptionVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(replyOption)
        return this
    }

    fun tapReplyOption(): ConversationViewPage {
        UiWaitUtils.waitElement(replyOption).click()
        return this
    }

    fun assertReplyPreviewVisible(message: String): ConversationViewPage {
        UiWaitUtils.waitElement(cancelReplyButton)
        val previewVisible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            try {
                val previewContainer = UiWaitUtils.findElementOrNull(cancelReplyButton)?.parent?.parent
                previewContainer?.findObject(By.text(message))?.visibleBounds?.isEmpty == false
            } catch (_: StaleObjectException) {
                false
            }
        }
        Assert.assertTrue("Reply preview does not contain message '$message'.", previewVisible)
        return this
    }

    fun assertReplyToMessageVisible(reply: String, originalMessage: String): ConversationViewPage {
        val replyVisible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            try {
                device.findObjects(By.text(reply)).any { replyElement ->
                    val quotedMessage = replyElement.parent?.findObject(By.text(originalMessage))
                    !replyElement.visibleBounds.isEmpty && quotedMessage?.visibleBounds?.isEmpty == false
                }
            } catch (_: StaleObjectException) {
                false
            }
        }
        Assert.assertTrue("Reply '$reply' does not quote message '$originalMessage' in the conversation.", replyVisible)
        return this
    }

    fun tapCopyMessageOption(): ConversationViewPage {
        UiWaitUtils.waitElement(copyMessageOption).click()
        return this
    }

    fun tapEditMessageOption(): ConversationViewPage {
        UiWaitUtils.waitElement(editMessageOption).click()
        return this
    }

    fun assertEditMessageOptionVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(editMessageOption)
        return this
    }

    fun editMessage(message: String): ConversationViewPage {
        val inputField = UiWaitUtils.waitElement(messageInputField)
        inputField.click()
        inputField.text = message
        return this
    }

    fun tapSendEditedMessageButton(): ConversationViewPage {
        UiWaitUtils.waitElement(editMessageOption).click()
        return this
    }

    fun assertEditedLabelAndTimestampVisible(message: String): ConversationViewPage {
        val messageContainer = UiWaitUtils.waitElement(UiSelectorParams(text = message)).parent
        val labels = messageContainer.findObjects(By.clazz("android.widget.TextView")).map { it.text.orEmpty() }

        Assert.assertTrue("Edited label is not visible for message '$message'.", "Edited" in labels)

        val timeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val currentTime = LocalTime.now()
        val expectedTimes = setOf(currentTime.format(timeFormatter), currentTime.minusMinutes(1).format(timeFormatter))
        Assert.assertTrue(
            "Edited timestamp is not visible for message '$message'. Actual labels: $labels",
            labels.any { it in expectedTimes }
        )
        return this
    }

    fun tapDeleteMessageOption(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteMessageOption).click()
        return this
    }

    fun assertDeleteMessageOptionsVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteForMeButton)
        return this
    }

    fun tapDeleteForEveryoneButton(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteForEveryoneButton).click()
        return this
    }

    fun tapDeleteForMeButton(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteForMeButton).click()
        return this
    }

    fun assertDeleteForMeConfirmationVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteForMeConfirmationText)
        return this
    }

    fun tapDeleteForMeConfirmButton(): ConversationViewPage {
        UiWaitUtils.waitElement(deleteForMeButton).click()
        return this
    }

    fun assertDeletedMessageLabelVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(deletedMessageLabel)
        return this
    }

    fun dismissClipboardOverlay(): ConversationViewPage {
        UiWaitUtils.waitFor(UiWaitUtils.VERY_SHORT_TIMEOUT)
        val overlayCenterY = device.displayHeight * 9 / 10
        device.swipe(device.displayWidth / 3, overlayCenterY, 0, overlayCenterY, 20)
        return this
    }

    fun assertBottomSheetIsVisible(): ConversationViewPage {
        val bottomSheet = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .findObject(UiSelector().className("android.view.View").instance(4))
        assertTrue("Bottom sheet is not visible", !bottomSheet.visibleBounds.isEmpty)
        return this
    }

    fun tapReadyTextFileMessageIfShown(displayName: String): ConversationViewPage {
        var readyRow: UiObject2? = null
        val openedOrReady = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            // Conversation downloads expose this label for the completed download's Ready icon.
            readyRow = device.findObject(
                By.clickable(true).hasDescendant(By.text(displayName)).hasDescendant(By.desc("Offline available"))
            )
            readyRow != null || device.currentPackageName == "com.android.chrome" ||
                device.hasObject(By.textStartsWith("Open with"))
        }
        assertTrue("File '$displayName' did not open or offer Ready to open", openedOrReady)
        readyRow?.click()
        return this
    }

    fun assertVideoFilenameAndTypeVisible(fileName: String): ConversationViewPage {
        UiWaitUtils.waitElement(UiSelectorParams(text = fileName.substringBeforeLast('.')))
        UiWaitUtils.waitElement(UiSelectorParams(textContains = "MP4 ("))
        return this
    }

    fun assertTxtMessageTypeVisible(fileName: String): ConversationViewPage {
        val file = UiWaitUtils.waitElement(UiSelectorParams(text = fileName))
        assertTrue("TXT header is missing for '$fileName'", file.parent.findObject(By.textStartsWith("TXT (")) != null)
        return this
    }

    fun assertOfflineActionsAbsentFromMessageMenu(): ConversationViewPage {
        UiWaitUtils.waitElement(UiSelectorParams(text = "Message Details"), timeout = UiWaitUtils.SHORT_WAIT)
        listOf("Make available offline", "Remove offline access").forEach { action ->
            assertFalse("'$action' is visible in the Conversation message menu", device.hasObject(By.text(action)))
        }
        return this
    }

    fun dismissMessageMenu(): ConversationViewPage {
        device.pressBack()
        return this
    }

    fun assertBottomSheetButtonsVisible_ReactionsDetailsReplyDownloadShareOpenDelete(): ConversationViewPage {
        val expectedButtons = listOf(
            "REACTIONS",
            "Message Details",
            "Reply",
            "Download",
            "Share",
            "Open",
            "Delete"
        )

        expectedButtons.forEach { expectedText ->
            val element = UiWaitUtils.waitElement(UiSelectorParams(text = expectedText))
            assertTrue("Button with text '$expectedText' is not visible", !element.visibleBounds.isEmpty)
            assertEquals(expectedText, element.text, "Button text does not match expected")
        }

        return this
    }

    fun assertTextMessageReactionOptionsVisible(): ConversationViewPage {
        val expectedOptions = listOf(
            "REACTIONS",
            "Message Details",
            "Copy text",
            "Reply",
            "Delete"
        )

        expectedOptions.forEach { expectedText ->
            val element = UiWaitUtils.waitElement(UiSelectorParams(text = expectedText))
            assertTrue("Option with text '$expectedText' is not visible", !element.visibleBounds.isEmpty)
            assertEquals(expectedText, element.text, "Option text does not match expected")
        }

        return this
    }

    fun tapReactionIcon(reaction: String): ConversationViewPage {
        val reactionIcon = UiWaitUtils.waitElement(UiSelectorParams(text = reaction))
        reactionIcon.click()
        return this
    }

    fun assertReactionAndUserCountVisible(reaction: String, userCount: Int): ConversationViewPage {
        val reactionContainer = By.clickable(true)
            .hasChild(By.text(reaction))
            .hasChild(By.text(userCount.toString()))
        val isVisible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.SHORT_TIMEOUT) {
            device.hasObject(reactionContainer)
        }

        assertTrue("Reaction '$reaction' with count '$userCount' is not visible", isVisible)

        return this
    }

    fun assertReactionNotVisible(reaction: String): ConversationViewPage {
        assertElementNotVisible(UiSelectorParams(text = reaction), "reaction '$reaction'")
        return this
    }

    fun tapDownloadButton(): ConversationViewPage {
        UiWaitUtils.waitElement(downloadButton).click()
        return this
    }

    fun assertFileActionModalIsVisible(timeout: Duration = 8.seconds): ConversationViewPage {
        val modalAnchors = listOf(modalTextLocator, saveButton, openButton, cancelButton)
        val visibleAnchor = UiWaitUtils.waitAnyVisible(
            selectors = modalAnchors,
            timeout = timeout,
            pollingInterval = 150.milliseconds
        )
        if (visibleAnchor == null) {
            throw AssertionError("The file action modal was not visible within ${timeout.inWholeMilliseconds}ms.")
        }
        return this
    }

    fun assertFileActionModalNotVisible(): ConversationViewPage {
        assertElementNotVisible(modalTextLocator, "file action modal", timeoutSeconds = 1)
        return this
    }

    fun assertImageFileWithNameIsVisible(fileName: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName))
        Assert.assertTrue("File with name '$fileName' is not visible", !fileNameElement.visibleBounds.isEmpty)
        return this
    }

    fun assertFileWithNameIsVisible(fileName3: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName3))
        Assert.assertTrue("File with name '$fileName3' is not visible", !fileNameElement.visibleBounds.isEmpty)
        return this
    }

    fun assertReceivingFilesProhibitedForFileVisible(fileName: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName))
        val prohibitedMessageVisible = fileNameElement.parent.children.any {
            it.text == "Receiving files is prohibited"
        }
        Assert.assertTrue(
            "Receiving files is not prohibited for file '$fileName'",
            prohibitedMessageVisible
        )
        return this
    }

    fun assertFileWithNameNotVisible(fileName: String): ConversationViewPage {
        assertElementNotVisible(fileWithName(fileName), "file with name '$fileName'")
        return this
    }

    fun clickFileWithName(fileName: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName))
        fileNameElement.click()
        return this
    }

    fun clickTextFileWithName(fileName3: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName3))
        fileNameElement.click()
        return this
    }

    fun assertDownloadModalButtonsAreVisible_Open_Save_Cancel(): ConversationViewPage {
        val expectedButtons = listOf(
            "Open",
            "Save",
            "Cancel"
        )

        expectedButtons.forEach { expectedText ->
            val element = UiWaitUtils.waitElement(UiSelectorParams(text = expectedText))
            assertTrue("Button with text '$expectedText' is not visible on the modal", !element.visibleBounds.isEmpty)
            assertEquals(expectedText, element.text, "Button text does not match expected")
        }

        return this
    }

    fun clickSaveButtonOnDownloadModal(timeout: Duration = 8.seconds): ConversationViewPage {
        UiWaitUtils.waitElement(saveButton, timeout = timeout).click()
        return this
    }

    fun clickOpenButtonOnDownloadModal(): ConversationViewPage {
        UiWaitUtils.waitElement(openButton).click()
        return this
    }

    fun waitForPreviousFileSavedToastToDisappear(timeout: Duration = 7.seconds): ConversationViewPage {
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = By.textContains(fileSavedToastMessage),
            timeout = timeout,
            errorMessage = "File saved toast did not disappear within ${timeout.inWholeMilliseconds}ms."
        )
        return this
    }

    fun assertFileSavedToast(
        expectedMessage: String,
        timeout: Duration = 7.seconds
    ): ConversationViewPage {
        val toastPattern = buildSavedFileToastPattern(expectedMessage)

        UiWaitUtils.waitUntilVisible(
            params = UiSelectorParams(
                textMatches = toastPattern
            ),
            timeout = timeout,
            errorMessage = "Toast '$expectedMessage' was not displayed within ${timeout.inWholeMilliseconds}ms."
        )
        return this
    }

    @Suppress("ReturnCount")
    private fun buildSavedFileToastPattern(expectedMessage: String): String {
        val suffix = " $fileSavedToastMessage"

        if (!expectedMessage.startsWith(fileSavedToastPrefix) || !expectedMessage.endsWith(suffix)) {
            return Regex.escape(expectedMessage)
        }

        val fileWithExtension = expectedMessage
            .removePrefix(fileSavedToastPrefix)
            .removeSuffix(suffix)

        val lastDotIndex = fileWithExtension.lastIndexOf('.')
        if (lastDotIndex <= 0 || lastDotIndex == fileWithExtension.lastIndex) {
            return Regex.escape(expectedMessage)
        }

        val fileName = fileWithExtension.substring(0, lastDotIndex)
        val extension = fileWithExtension.substring(lastDotIndex + 1)

        return buildString {
            append(Regex.escape(fileSavedToastPrefix))
            append(Regex.escape(fileName))
            append("(?: \\([0-9]+\\))?\\.")
            append(Regex.escape(extension))
            append(Regex.escape(suffix))
        }
    }

    fun scrollToLatestFile(fileName: String): ConversationViewPage {
        val fileVisible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            if (findElementOrNull(fileWithName(fileName))?.visibleBounds?.isEmpty == false) {
                return@retryUntilTimeout true
            }
            waitElement(conversationMessages).swipe(Direction.UP, 0.5f)
            false
        }
        Assert.assertTrue("File '$fileName' is not visible after scrolling through the conversation", fileVisible)
        return this
    }

    fun scrollToEarlierMessages(): ConversationViewPage {
        val scrollable = UiScrollable(UiSelector().scrollable(true))
        scrollable.setAsVerticalList()
        scrollable.flingToBeginning(10)
        UiWaitUtils.waitElement(UiSelectorParams(description = "Scroll to end of conversation"))
        return this
    }

    fun scrollToLatestMessages(): ConversationViewPage {
        UiWaitUtils.waitElement(messageInputField)
        val scrollToEnd = UiSelectorParams(description = "Scroll to end of conversation")
        UiWaitUtils.findElementOrNull(scrollToEnd)?.click()
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = scrollToEnd.toBySelector(),
            errorMessage = "The conversation did not scroll to its latest messages."
        )
        return this
    }

    fun scrollToBottomOfConversationScreen() {
        try {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

            // Create a scrollable container (finds first scrollable layout on screen)
            val scrollable = UiScrollable(UiSelector().scrollable(true))
            scrollable.setAsVerticalList()

            // Perform fling (fast scroll) to the bottom
            val success = scrollable.flingToEnd(10)
            println("✅ Scrolled to bottom: $success")
        } catch (e: Exception) {
            println("Failed to scroll: ${e.message}")
        }
    }

    fun scrollToTopOfConversationScreen() {
        try {
            val scrollable = UiScrollable(UiSelector().scrollable(true))
            scrollable.setAsVerticalList()
            scrollable.flingToBeginning(10)
        } catch (e: Exception) {
            println("Failed to scroll: ${e.message}")
        }
    }

    fun tapDownloadButtonOnVideoFile(): ConversationViewPage {
        UiWaitUtils.waitElement(downloadButtonOnVideoFile).click()
        return this
    }

    // TODO: Replace this scoped Play-icon check when the Cells video control has an accessibility label.
    @Suppress("MagicNumber")
    fun openCellsVideoMessage(fileName: String): ConversationViewPage {
        UiWaitUtils.waitElement(fileWithName(fileName))
        val radius = (13 * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density).toInt()
        val ready = UiWaitUtils.retryUntilTimeout(UiWaitUtils.LONG_TIMEOUT) {
            val name = findElementOrNull(fileWithName(fileName)) ?: return@retryUntilTimeout false
            val preview = name.parent.children.last().visibleBounds
            val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            try {
                val x = preview.centerX()
                val y = preview.centerY()
                screenshot.getPixel(x, y) == Color.BLACK &&
                    listOf(-radius to 0, radius to 0, 0 to -radius, 0 to radius).all { (dx, dy) ->
                        screenshot.getPixel(x + dx, y + dy) == Color.WHITE
                    }
            } finally {
                screenshot.recycle()
            }
        }
        Assert.assertTrue("Play is not visible on the video message '$fileName'", ready)
        // MIUI's filename/header increases the card bounds; tap the preview centre where Play is drawn.
        val video = if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) {
            UiWaitUtils.waitElement(fileWithName(fileName)).parent.children.last()
        } else {
            device.findObject(By.clickable(true).hasDescendant(By.text(fileName)))
                ?: throw AssertionError("Video message '$fileName' is not clickable")
        }
        video.click()
        return this
    }

    fun tapToPlayVideoFile(fileName: String): ConversationViewPage {
        val fileNameElement = UiWaitUtils.waitElement(fileWithName(fileName))
        val videoPreview = fileNameElement.parent.children.firstOrNull {
            it.className == "android.view.View" && it.isClickable
        }
            ?: throw AssertionError("Video preview for '$fileName' was not visible.")
        val bounds = videoPreview.visibleBounds
        device.click(bounds.centerX(), bounds.centerY())
        return this
    }

    fun assertWireAppIsNotInForeground() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val currentPackage = device.currentPackageName
        assertFalse(
            "Wire app is still in foreground: $currentPackage",
            currentPackage.contains("APP_")
        )
    }

    fun typeMessageInInputField(message: String): ConversationViewPage {
        val field = UiWaitUtils.waitElement(messageInputField)
        field.click()
        field.text = message
        return this
    }

    fun assertQrImageAttachedToComposer(expectedValue: String): ConversationViewPage {
        val found = UiWaitUtils.retryUntilTimeout(UiWaitUtils.LONG_TIMEOUT) {
            val input = UiWaitUtils.waitElement(typeMessageField).visibleBounds
            qrCodeInScreenArea(Rect(0, input.bottom, device.displayWidth, device.displayHeight)) == expectedValue
        }
        Assert.assertTrue("The imported QR image is not attached to the message composer", found)
        return this
    }

    fun assertQrImageVisibleInMessageHistory(expectedValue: String): ConversationViewPage {
        val found = UiWaitUtils.retryUntilTimeout(UiWaitUtils.VERY_LONG_TIMEOUT) {
            val input = UiWaitUtils.waitElement(typeMessageField).visibleBounds
            qrCodeInScreenArea(Rect(0, 0, device.displayWidth, input.top)) == expectedValue
        }
        Assert.assertTrue("The expected QR image is not visible in the conversation's message history", found)
        return this
    }

    fun assertQrImageAbsentFromConversation(expectedValue: String): ConversationViewPage {
        UiWaitUtils.waitElement(typeMessageField)
        Assert.assertNotEquals(
            "The Viewer conversation received the imported image",
            expectedValue,
            qrCodeInScreenArea(Rect(0, 0, device.displayWidth, device.displayHeight))
        )
        return this
    }

    // TODO: Use an accessibility locator when Cells image attachments expose one.
    fun tapQrImageAttachment(expectedValue: String): ConversationViewPage {
        val messages = UiWaitUtils.waitElement(conversationMessages)
        val image = messages.findObjects(By.clickable(true))
            .sortedBy { it.visibleBounds.width() * it.visibleBounds.height() }
            .firstOrNull {
                val bounds = it.visibleBounds
                !bounds.isEmpty && qrCodeInScreenArea(bounds) == expectedValue
            } ?: throw AssertionError("A clickable image attachment containing QR '$expectedValue' was not found")
        image.click()
        return this
    }

    fun tapScrollToEndOfConversationButton(): ConversationViewPage {
        UiWaitUtils.waitElement(
            UiSelectorParams(description = "Scroll to end of conversation"),
            timeout = UiWaitUtils.SHORT_WAIT
        ).click()
        return this
    }

    @Suppress("MagicNumber")
    fun scrollUntilOlderQrImageVisible(expectedValue: String): ConversationViewPage {
        val visible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.LONG_TIMEOUT) {
            val input = findElementOrNull(typeMessageField)?.visibleBounds ?: return@retryUntilTimeout false
            val messages = findElementOrNull(conversationMessages) ?: return@retryUntilTimeout false
            if (qrCodeInScreenArea(Rect(0, 0, device.displayWidth, input.top)) == expectedValue) {
                true
            } else {
                // Scroll the first image above the composer when the security notice occupies the top of history.
                val atStart = device.hasObject(By.textContains("Communication in Wire is always secured."))
                messages.scroll(if (atStart) Direction.DOWN else Direction.UP, 0.3f)
                false
            }
        }
        Assert.assertTrue("The older image thumbnail does not show QR content '$expectedValue'", visible)
        return this
    }

    fun assertSendButtonEnabledOnMessageComposer(): ConversationViewPage {
        val enabled = UiWaitUtils.retryUntilTimeout(UiWaitUtils.VERY_LONG_TIMEOUT) {
            device.findObject(By.clickable(true).hasDescendant(By.desc("Send")))?.isEnabled == true
        }
        Assert.assertTrue("The message composer's Send button did not become enabled", enabled)
        return this
    }

    fun clickSendButton(): ConversationViewPage {
        UiWaitUtils.waitElement(sendButton).click()
        return this
    }

    fun assertUserVisibleInMentionList(userName: String): ConversationViewPage {
        userInMentionList(userName)
        return this
    }

    fun tapUserInMentionList(userName: String): ConversationViewPage {
        userInMentionList(userName).click()
        return this
    }

    fun assertRetryButtonVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(retryButton)
        return this
    }

    fun tapRetryButton(): ConversationViewPage {
        UiWaitUtils.waitElement(retryButton).click()
        return this
    }

    fun assertCancelButtonVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(cancelButton)
        return this
    }

    fun tapCancelButton(): ConversationViewPage {
        UiWaitUtils.waitElement(cancelButton).click()
        return this
    }

    fun assertSentMessageIsVisibleInCurrentConversation(message: String): ConversationViewPage =
        assertOutgoingTextMessageVisible(message)

    fun assertOutgoingTextMessageVisible(message: String): ConversationViewPage {
        val messageSelector = UiSelectorParams(text = message)
        val messageElement = UiWaitUtils.waitElement(messageSelector)

        Assert.assertTrue(
            "Message '$message' is not visible in the conversation",
            !messageElement.visibleBounds.isEmpty
        )
        return this
    }

    fun assertPollMessageVisible(message: String): ConversationViewPage {
        UiWaitUtils.waitElement(pollMessage(message))
        return this
    }

    fun assertPollButtonVisible(buttonName: String): ConversationViewPage {
        UiWaitUtils.waitElement(pollButton(buttonName))
        return this
    }

    fun tapPollButton(buttonName: String): ConversationViewPage {
        UiWaitUtils.waitElement(pollButton(buttonName)).click()
        return this
    }

    fun assertPollButtonSelected(buttonName: String): ConversationViewPage {
        val selectionCompleted = UiWaitUtils.retryUntilTimeout(UiWaitUtils.SHORT_TIMEOUT) {
            val buttonContainer = findElementOrNull(pollButton(buttonName))?.parent
                ?: return@retryUntilTimeout false
            buttonContainer.findObject(By.clazz("android.widget.ProgressBar")) == null
        }
        Assert.assertTrue("Poll button '$buttonName' is not selected.", selectionCompleted)
        return this
    }

    fun assertConversationVerified(): ConversationViewPage {
        UiWaitUtils.waitElement(verifiedProteusConversation)
        return this
    }

    fun assertConversationNoLongerVerifiedAlertVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(conversationNoLongerVerifiedAlert)
        return this
    }

    fun tapSendAnywayButtonOnDegradationAlert(): ConversationViewPage {
        UiWaitUtils.waitElement(sendAnywayButton).click()
        return this
    }

    fun assertMessageIsDisplayedInConversationView(): ConversationViewPage {
        val message = UiWaitUtils.waitElement(anyTextMessage).text.orEmpty()
        Assert.assertTrue("Sent message is not displayed in the conversation view.", message.isNotEmpty())
        Assert.assertFalse("No message is displayed in the conversation view.", message.contains("Type a message"))
        return this
    }

    fun assertMessageNotVisible(text: String, timeoutSeconds: Int = 5) {
        val notVisible = UiWaitUtils.retryUntilTimeout(
            timeout = timeoutSeconds.seconds,
            pollingInterval = UiWaitUtils.POLLING_SLOW
        ) {
            findElementOrNull(UiSelectorParams(text = text)) == null
        }
        if (!notVisible) {
            throw AssertionError(
                "Expected message '$text' to be absent, but it was found within ${timeoutSeconds}s.",
                AssertionError("Message '$text' is still present in the conversation.")
            )
        }
    }

    fun assertTextMessageNotVisibleInCurrentConversation(message: String): ConversationViewPage {
        assertElementNotVisible(
            UiSelectorParams(text = message, className = "android.widget.TextView"),
            "text message in current conversation"
        )
        return this
    }

    fun tapBackButtonToCloseConversationViewPage(timeout: Duration = UiWaitUtils.SHORT_TIMEOUT): ConversationViewPage {
        val closed = UiWaitUtils.retryUntilTimeout(
            timeout = timeout,
            pollingInterval = UiWaitUtils.POLLING_DEFAULT
        ) {
            UiWaitUtils.clickWhenClickable(
                backButton,
                timeout = UiWaitUtils.POLLING_DEFAULT,
                pollingInterval = UiWaitUtils.POLLING_FAST
            )
            !isConversationViewStillVisible()
        }

        if (!closed) {
            throw AssertionError("Conversation view was still visible after tapping back within ${timeout.inWholeMilliseconds}ms")
        }

        return this
    }

    private fun isConversationViewStillVisible(): Boolean {
        return try {
            val backButtonVisible = findElementOrNull(backButton)?.let { !it.visibleBounds.isEmpty } == true
            val typeMessageVisible = findElementOrNull(typeMessageField)?.let { !it.visibleBounds.isEmpty } == true
            val sendButtonVisible = findElementOrNull(sendButton)?.let { !it.visibleBounds.isEmpty } == true
            backButtonVisible || typeMessageVisible || sendButtonVisible
        } catch (_: StaleObjectException) {
            false
        }
    }

    fun tapMessageInInputField(): ConversationViewPage {
        val inputField = UiWaitUtils.waitElement(messageInputField)
        inputField.click()
        return this
    }

    fun pasteCopiedTextIntoMessageInputField(expectedText: String): ConversationViewPage {
        tapMessageInInputField()
        device.pressKeyCode(KeyEvent.KEYCODE_PASTE)
        UiWaitUtils.waitFor(UiWaitUtils.SHORT_WAIT)
        val pastedText = UiWaitUtils.waitElement(messageInputField).text
        assertEquals(expectedText, pastedText, "Pasted text does not match the copied message.")
        return this
    }

    fun pasteClipboardIntoMessageInputField(): ConversationViewPage {
        tapMessageInInputField()
        device.pressKeyCode(KeyEvent.KEYCODE_PASTE)
        return this
    }

    fun assertGuestLinkVisibleInCurrentConversation(): ConversationViewPage {
        UiWaitUtils.waitElement(guestLink)
        return this
    }

    fun tapSelfDeleteTimerButton(): ConversationViewPage {
        val button = UiWaitUtils.waitElement(selfDeleteTimerButton)
        button.click()
        return this
    }

    fun assertSelfDeleteTimerButtonVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(selfDeleteTimerButton)
        return this
    }

    fun assertSelfDeleteTimerOptionsNotVisible(): ConversationViewPage {
        listOf("OFF", "10 seconds", "1 minute", "5 minutes", "1 hour", "1 day", "7 days", "4 weeks").forEach {
            assertElementNotVisible(selfDeleteOption(it), "self-deleting timer option '$it'", timeoutSeconds = 1)
        }
        return this
    }

    fun assertSelfDeleteOptionVisible(label: String) {
        try {
            UiWaitUtils.waitElement(selfDeleteOption(label))
        } catch (e: AssertionError) {
            throw AssertionError("Self-destruct option '$label' is not visible", e)
        }
    }

    fun assertSelfDeleteOptionSelected(label: String) {
        val option = UiWaitUtils.waitElement(selfDeleteOption(label))
        Assert.assertTrue("Self-destruct option '$label' is not selected", option.parent?.isChecked == true)
    }

    fun tapSelfDeleteOption(label: String) {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val element = device.findObject(
            UiSelector().text(label).className("android.widget.TextView")
        )
        element.click()
    }

    fun tapSharingOption(label: String) {
        val element = UiWaitUtils.waitAnyVisible(sharingOption(label))
            ?: throw AssertionError("Sharing option '$label' is not visible")
        element.click()
    }

    fun assertSelfDeletingMessageLabelVisible() {
        try {
            UiWaitUtils.waitElement(selfDeletingMessageLabel)
        } catch (e: AssertionError) {
            throw AssertionError("'Self-deleting message' label is not visible", e)
        }
    }

    fun assertReceivedMessageIsVisibleInCurrentConversation(message: String): ConversationViewPage {
        val messageSelector = UiSelectorParams(text = message)

        try {
            UiWaitUtils.waitElement(messageSelector)
        } catch (e: AssertionError) {
            throw AssertionError("Message '$message' was not found or not visible in the conversation.", e)
        }

        return this
    }

    fun assertUserAvailabilityStatusIconVisible(userName: String): ConversationViewPage {
        val statusIconVisible = UiWaitUtils.retryUntilTimeout(UiWaitUtils.DEFAULT_TIMEOUT) {
            try {
                device.findObjects(By.text(userName)).any { userNameElement ->
                    generateSequence(userNameElement) { it.parent }
                        .take(7)
                        .any { parent ->
                            parent.findObject(By.res("status_indicator"))?.visibleBounds?.isEmpty == false
                        }
                }
            } catch (_: StaleObjectException) {
                false
            }
        }
        Assert.assertTrue(
            "Status icon is not displayed next to user '$userName' in the conversation.",
            statusIconVisible
        )
        return this
    }

    fun tapLinkInCurrentConversation(link: String): ConversationViewPage {
        UiWaitUtils.waitElement(UiSelectorParams(text = link)).click()
        return this
    }

    fun assertLinkOpeningAlertVisible(link: String): ConversationViewPage {
        val alertText = UiWaitUtils.waitElement(
            UiSelectorParams(textContains = "This will take you to")
        ).text.orEmpty()
        if (!alertText.contains(link)) {
            throw AssertionError("Link opening alert does not contain '$link'.")
        }
        return this
    }

    fun tapOpenButtonOnLinkAlert(): ConversationViewPage {
        UiWaitUtils.waitElement(openButton).click()
        return this
    }

    fun assertSystemMessageVisible(message: String) = apply { waitElement(UiSelectorParams(textContains = message)) }

    fun assertSystemMessageNotVisible(message: String): ConversationViewPage {
        assertElementNotVisible(UiSelectorParams(textContains = message), "system message '$message'")
        return this
    }

    fun assertSystemMessageVisibleOnlyOnce(message: String): ConversationViewPage {
        UiWaitUtils.waitElement(UiSelectorParams(textContains = message))
        val messages = device.findObjects(By.textContains(message))
        Assert.assertEquals("System message '$message' is duplicated.", 1, messages.size)
        return this
    }

    fun assertVisibleMentionedNameIs(mentionedName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(UiSelectorParams(text = mentionedName))
        } catch (e: AssertionError) {
            throw AssertionError("Mention '$mentionedName' is not visible in the conversation", e)
        }

        return this
    }

    fun assertConversationScreenVisible(): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(typeMessageField)
        } catch (e: AssertionError) {
            throw AssertionError("Conversation screen is not visible: 'Type a message' field not found.", e)
        }

        return this
    }

    fun assertConversationScreenNotVisible(): ConversationViewPage {
        assertElementNotVisible(typeMessageField, "conversation screen")
        return this
    }

    fun assertChannelConversationInForeground(conversationName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(conversationDetailsGroup(conversationName))
        } catch (e: AssertionError) {
            throw AssertionError("Channel conversation '$conversationName' is not in foreground.", e)
        }
        return this
    }

    fun assertGroupConversationInForeground(conversationName: String): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(conversationDetailsGroup(conversationName))
        } catch (e: AssertionError) {
            throw AssertionError("Group conversation '$conversationName' is not in foreground.", e)
        }
        return this
    }

    fun tapGroupConversationHeader(conversationName: String): ConversationViewPage {
        UiWaitUtils.waitElement(conversationDetailsGroup(conversationName)).click()
        return this
    }

    fun assertGroupConversationDetailsDisabled(conversationName: String): ConversationViewPage {
        UiWaitUtils.waitElement(conversationDetailsGroup(conversationName))
        Assert.assertFalse(
            "Removed participant can open Conversation details",
            device.hasObject(By.clickable(true).enabled(true).hasDescendant(By.text(conversationName)))
        )
        Assert.assertFalse("Conversation details opened after removal", device.hasObject(By.text("Conversation Details")))
        return this
    }

    fun assertOneOnOneConversationInForeground(userName: String): ConversationViewPage {
        UiWaitUtils.waitElement(conversationDetails1On1(userName))
        UiWaitUtils.waitElement(typeMessageField)
        return this
    }

    fun assertGuestsAndAppsBannerVisible(): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(guestsAndAppsBanner)
        } catch (e: AssertionError) {
            throw AssertionError("'Guests and apps are present' banner is not visible in conversation view", e)
        }

        return this
    }

    fun assertConversationBannerVisible(expectedMessage: String): ConversationViewPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = UiSelectorParams(text = expectedMessage),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "'$expectedMessage' banner is not visible in conversation view."
        )
        return this
    }

    fun assertConversationBannerNotVisible(expectedMessage: String): ConversationViewPage {
        assertElementNotVisible(
            params = UiSelectorParams(text = expectedMessage),
            description = "'$expectedMessage' banner",
            timeoutSeconds = 2
        )
        return this
    }

    fun assertTopOfConversationViewPageVisible(): ConversationViewPage {
        try {
            UiWaitUtils.waitElement(topOfConversationViewPageMessage)
        } catch (e: AssertionError) {
            throw AssertionError(
                "Top-of-conversation message is not visible in conversation view.",
                e
            )
        }

        return this
    }

    fun click1On1ConversationDetails(userName: String): ConversationViewPage {
        val params = conversationDetails1On1(userName)
        UiWaitUtils.waitElement(backButton, timeout = UiWaitUtils.MEDIUM_TIMEOUT)

        val detailsOpened = UiWaitUtils.retryUntilTimeout(
            timeout = UiWaitUtils.MEDIUM_TIMEOUT,
            pollingInterval = UiWaitUtils.POLLING_DEFAULT
        ) {
            UiWaitUtils.clickWhenClickable(
                params = params,
                timeout = UiWaitUtils.POLLING_DEFAULT,
                pollingInterval = UiWaitUtils.POLLING_FAST
            )
            findElementOrNull(conversationOptionsButton)?.let { !it.visibleBounds.isEmpty } == true
        }

        if (!detailsOpened) {
            throw AssertionError("1:1 conversation details for user '$userName' did not open.")
        }
        return this
    }

    fun clickOnGroupConversationDetails(userName: String): ConversationViewPage {
        val header = By.clickable(true).enabled(true).hasDescendant(By.text(userName))
        UiWaitUtils.waitElement(backButton, timeout = UiWaitUtils.MEDIUM_TIMEOUT)

        val detailsOpened = UiWaitUtils.retryUntilTimeout(UiWaitUtils.MEDIUM_TIMEOUT) {
            if (device.hasObject(closeConversationDetailsButton)) {
                return@retryUntilTimeout true
            }
            // Only retry on the conversation toolbar. The details screen repeats the name in an editable row.
            try {
                val titleButton = findElementOrNull(backButton)?.parent?.findObject(header)
                    ?: return@retryUntilTimeout false
                titleButton.click()
            } catch (_: StaleObjectException) {
                return@retryUntilTimeout false
            }
            device.wait(Until.hasObject(closeConversationDetailsButton), UiWaitUtils.SHORT_WAIT.inWholeMilliseconds)
        }

        if (!detailsOpened) {
            throw AssertionError("Group conversation details for user '$userName' did not open.")
        }
        return this
    }

    fun clickOnChannelConversationDetails(conversationName: String) = clickOnGroupConversationDetails(conversationName)

    fun iTapStartCallButton(): ConversationViewPage {
        UiWaitUtils.waitElement(startCallButton).click()
        return this
    }

    fun iTapFileSharingButton(): ConversationViewPage {
        UiWaitUtils.waitElement(attachNewFileButton).click()
        return this
    }

    fun assertSharingOptionVisible(label: String) {
        if (UiWaitUtils.waitAnyVisible(sharingOption(label)) == null) {
            throw AssertionError("Sharing option '$label' is not visible")
        }
    }

    fun assertSharingOptionNotVisible(label: String) {
        sharingOption(label).forEach { selector ->
            assertElementNotVisible(selector, "sharing option '$label'", timeoutSeconds = 1)
        }
    }

    fun iSeeSentQrCodeImageInCurrentConversation(): ConversationViewPage {

        try {
            UiWaitUtils.waitElement(sentQRImage)
        } catch (e: AssertionError) {
            throw AssertionError("Sent qrCodeImage is not visible in current conversation", e)
        }
        return this
    }

    fun assertImageIsVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(sentQRImage)
        return this
    }

    fun tapImageMessage(): ConversationViewPage {
        UiWaitUtils.waitElement(sentQRImage).click()
        return this
    }

    fun longPressImageMessage(): ConversationViewPage {
        val image = UiWaitUtils.waitElement(sentQRImage)
        val center = image.visibleCenter
        device.swipe(center.x, center.y, center.x, center.y, 120)
        return this
    }

    fun assertImageContextMenuButtonVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(imageContextMenuButton)
        return this
    }

    fun tapImageContextMenuButton(): ConversationViewPage {
        UiWaitUtils.waitElement(imageContextMenuButton).click()
        return this
    }

    fun assertImageContextMenuOptionsVisible(): ConversationViewPage {
        UiWaitUtils.waitElement(downloadButton)
        UiWaitUtils.waitElement(deleteImageOption)
        return this
    }

    fun assertSelfDeletingImageContextMenuOptionsVisible(): ConversationViewPage {
        listOf("Download", "Delete", "Message Details").forEach {
            UiWaitUtils.waitElement(UiSelectorParams(text = it))
        }
        listOf("Reply", "Copy text", "Edit text", "REACTIONS").forEach {
            assertElementNotVisible(UiSelectorParams(text = it), "context menu option '$it'", timeoutSeconds = 1)
        }
        return this
    }

    fun assertImageSavedToDownloadsToastVisible(): ConversationViewPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = UiSelectorParams(text = "Saved to Downloads folder"),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Saved to Downloads folder toast was not visible."
        )
        return this
    }

    fun assertImageNotVisible(timeoutSeconds: Int = 5): ConversationViewPage {
        assertElementNotVisible(sentQRImage, "image", timeoutSeconds)
        return this
    }

    fun iSeeLocationMapContainer(): ConversationViewPage {

        try {
            UiWaitUtils.waitElement(sharedLocationContainer)
        } catch (e: AssertionError) {
            throw AssertionError("Location map container is not visible", e)
        }
        return this
    }

    fun assertRestoredBackupMessageIsVisibleInCurrentConversation(message: String): ConversationViewPage {
        val messageSelector = UiSelectorParams(text = message)

        try {
            UiWaitUtils.waitElement(messageSelector)
        } catch (e: AssertionError) {
            throw AssertionError("Message '$message' was not found or not visible in the conversation.", e)
        }

        return this
    }

    fun waitUntilConversationTurnsMls(
        timeout: Duration = 20.seconds,
        settleAfterDetected: Duration = Duration.ZERO
    ): ConversationViewPage {
        val mlsMarker = UiWaitUtils.waitAnyVisible(
            selectors = mlsUpgradeMessageSelectors,
            timeout = timeout,
            pollingInterval = 200.milliseconds
        )
        if (mlsMarker != null) {
            // MLS banner can appear slightly before the conversation is fully ready for a first outbound message.
            if (settleAfterDetected > Duration.ZERO) {
                UiWaitUtils.waitFor(settleAfterDetected)
            }
            return this
        }
        throw AssertionError("MLS upgrade system message was not visible within ${timeout.inWholeMilliseconds}ms.")
    }

    fun tapPingButton(): ConversationViewPage {
        UiWaitUtils.waitElement(pingButton).click()
        return this
    }

    fun tapPingButtonModal(): ConversationViewPage {
        UiWaitUtils.waitElement(pingButtonOnModal).click()
        return this
    }

    fun iSeePingModalWithText(message: String): ConversationViewPage {
        val messageSelector = UiSelectorParams(text = message)

        try {
            UiWaitUtils.waitElement(messageSelector)
        } catch (e: AssertionError) {
            throw AssertionError("Message '$message' is not not visible on ping modal.", e)
        }

        return this
    }
}
