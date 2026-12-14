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
package com.wire.android.tests.core.e2eTests

import android.Manifest
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import backendUtils.team.TeamRoles
import com.wire.android.tests.core.BaseUiTest
import com.wire.android.tests.support.UiAutomatorSetup
import com.wire.android.tests.support.tags.Category
import com.wire.android.tests.support.tags.TestCaseId
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import uiautomatorutils.PermissionUtils.grantRuntimePermsForForegroundApp
import uiautomatorutils.KeyboardUtils.closeKeyboardIfOpened
import uiautomatorutils.UiWaitUtils
import user.usermanager.ClientUserManager
import user.utils.ClientUser
import kotlin.time.Duration.Companion.seconds

@Suppress("LargeClass")
@RunWith(AndroidJUnit4::class)
class AudioMessages : BaseUiTest() {
    private var member1: ClientUser? = null

    @Before
    fun setUp() {
        initCommonTestHelpers()
        device = UiAutomatorSetup.start(UiAutomatorSetup.APP_ALPHA)
        grantRuntimePermsForForegroundApp(device, Manifest.permission.RECORD_AUDIO)
    }

    @Suppress("LongMethod")
    @TestCaseId("TC-13085")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenRecordedVoiceNote_whenDiscardingAndRecordingReplacement_thenOnlyReplacementIsPlayableAndSent() {
        step("Given TeamOwner creates team AudioDiscard") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "AudioDiscard",
                "en_US",
                true,
                backendClient,
                context
            )
        }

        step("And TeamOwner configures MLS for AudioDiscard") {
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "AudioDiscard", backendClient)
        }

        step("And TeamOwner adds Member1 to AudioDiscard") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "AudioDiscard",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for TeamOwner and Member1") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And TeamOwner creates Conversation AudioDiscard with Member1") {
            testServiceHelper.userCreatesMLSGroupConversation(
                "user1Name",
                "user2Name",
                "AudioDiscard",
                "Device1"
            )
        }

        step("And Member1 is selected as the logged-in user") {
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(requireNotNull(member1))
        }

        step("And Member1 signs in to Staging and completes the login prompts") {
            pages.registrationPage.assertEmailWelcomePage()
            loginToStagingAs(requireNotNull(member1))
        }

        step("And Member1 opens Conversation AudioDiscard with no voice notes") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("AudioDiscard")
                clickGroupConversation("AudioDiscard")
            }
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        step("When Member1 records a five-second voice note and taps Stop") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                tapRecordAudioButton()
                waitForRecordingTime("00:05")
                tapStopRecordingAudioButton()
                assertAudioMessageWasRecorded()
            }
        }

        step("And Member1 taps Close and confirms Discard") {
            pages.conversationViewPage.apply {
                closeAudioRecording()
                confirmDiscardAudioRecording()
            }
        }

        step("Then Conversation AudioDiscard contains no voice note") {
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        step("When Member1 opens the recorder again and records an eight-second replacement") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                tapRecordAudioButton()
                waitForRecordingTime("00:08")
                tapStopRecordingAudioButton()
                assertAudioMessageWasRecorded()
            }
        }

        var replacementDuration = ""

        step("Then the replacement preview lasts at least eight seconds and plays through to completion") {
            pages.conversationViewPage.apply {
                replacementDuration = recordedAudioDuration()
                assertTrue("Replacement duration is shorter than eight seconds", replacementDuration >= "00:08")
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the replacement voice note") {
            pages.conversationViewPage.sendRecordedAudioMessage()
        }

        step("Then Conversation AudioDiscard has one voice note matching the replacement duration and it plays to completion") {
            pages.conversationViewPage.apply {
                assertSingleAudioMessageWithDuration(replacementDuration)
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }
    }

    @Suppress("LongMethod")
    @TestCaseId("TC-13086")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenOpenConversation_whenSendingTwoConsecutiveVoiceNotes_thenBothAreSentAndRemainSeparatelyPlayable() {
        step("Given TeamOwner creates team AudioConsecutive") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "AudioConsecutive",
                "en_US",
                true,
                backendClient,
                context
            )
        }

        step("And TeamOwner configures MLS for AudioConsecutive") {
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "AudioConsecutive", backendClient)
        }

        step("And TeamOwner adds Member1 to AudioConsecutive") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "AudioConsecutive",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for TeamOwner and Member1") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And TeamOwner creates Conversation AudioConsecutive with Member1") {
            testServiceHelper.userCreatesMLSGroupConversation(
                "user1Name",
                "user2Name",
                "AudioConsecutive",
                "Device1"
            )
        }

        step("And Member1 is selected as the logged-in user") {
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(requireNotNull(member1))
        }

        step("And Member1 signs in to Staging and completes the login prompts") {
            pages.registrationPage.assertEmailWelcomePage()
            loginToStagingAs(requireNotNull(member1))
        }

        step("And Member1 opens Conversation AudioConsecutive with no voice notes") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("AudioConsecutive")
                clickGroupConversation("AudioConsecutive")
            }
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        var firstDuration = ""
        var secondDuration = ""

        step("When Member1 records a five-second voice note with Apply audio filter OFF and taps Stop") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(false)
                tapRecordAudioButton()
                waitForRecordingTime("00:05")
                tapStopRecordingAudioButton()
                assertAudioMessageWasRecorded()
            }
        }

        step("Then the first preview lasts at least five seconds and plays through to completion") {
            pages.conversationViewPage.apply {
                firstDuration = recordedAudioDuration()
                assertTrue("First recording is shorter than five seconds", firstDuration >= "00:05")
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the first note and immediately starts a second recording with the filter OFF") {
            pages.conversationViewPage.apply {
                sendRecordedAudioMessage()
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(false)
                tapRecordAudioButton()
                waitForRecordingTime("00:08")
                tapStopRecordingAudioButton()
            }
        }

        step("Then the second preview lasts at least eight seconds and plays through to completion") {
            pages.conversationViewPage.apply {
                assertAudioRecordingReadyToSend()
                secondDuration = recordedAudioDuration()
                assertTrue("Second recording is shorter than eight seconds", secondDuration >= "00:08")
                assertTrue("The second recording must have its own longer duration", secondDuration > firstDuration)
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the second voice note") {
            pages.conversationViewPage.sendRecordedAudioMessage()
        }

        step("Then Conversation AudioConsecutive contains two separate notes matching both preview durations") {
            pages.conversationViewPage.assertAudioMessagesWithDurations(firstDuration, secondDuration)
        }

        step("And Member1 plays one sent voice note through to completion") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("And Member1 plays the other sent voice note through to completion") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage(1)
                assertAudioPlaybackCompletes(1)
            }
        }
    }

    @Suppress("LongMethod")
    @TestCaseId("TC-13087")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenFilteredRecording_whenDiscardingAfterStop_thenReplacementAndUnfilteredVoiceNotesRemainPlayable() {
        step("Given TeamOwner creates team AudioFilterDiscard") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "AudioFilterDiscard",
                "en_US",
                true,
                backendClient,
                context
            )
        }

        step("And TeamOwner configures MLS for AudioFilterDiscard") {
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "AudioFilterDiscard", backendClient)
        }

        step("And TeamOwner adds Member1 to AudioFilterDiscard") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "AudioFilterDiscard",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for TeamOwner and Member1") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And TeamOwner creates Conversation AudioFilterDiscard with Member1") {
            testServiceHelper.userCreatesMLSGroupConversation(
                "user1Name",
                "user2Name",
                "AudioFilterDiscard",
                "Device1"
            )
        }

        step("And Member1 is selected as the logged-in user") {
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(requireNotNull(member1))
        }

        step("And Member1 signs in to Staging and completes the login prompts") {
            pages.registrationPage.assertEmailWelcomePage()
            loginToStagingAs(requireNotNull(member1))
        }

        step("And Member1 opens Conversation AudioFilterDiscard with no voice notes") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("AudioFilterDiscard")
                clickGroupConversation("AudioFilterDiscard")
            }
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        var filteredDuration = ""
        var unfilteredDuration = ""

        step("When Member1 enables Apply audio filter and records for five seconds") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(true)
                tapRecordAudioButton()
                waitForRecordingTime("00:05")
            }
        }

        step("And Member1 taps Stop, immediately taps Close and confirms Discard") {
            pages.conversationViewPage.apply {
                stopRecordingAndImmediatelyDiscard()
            }
        }

        step("Then Conversation AudioFilterDiscard contains no voice note") {
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        step("When Member1 immediately starts a replacement with Apply audio filter ON") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(true)
                tapRecordAudioButton()
            }
        }

        step("Then the replacement keeps recording for five seconds without becoming a sendable preview") {
            pages.conversationViewPage.assertRecordingContinuesUntil("00:05")
        }

        step("When Member1 taps Stop for the replacement recorded with the filter ON") {
            pages.conversationViewPage.tapStopRecordingAudioButton()
        }

        step("Then the replacement preview lasts at least five seconds and plays through to completion") {
            pages.conversationViewPage.apply {
                assertAudioRecordingReadyToSend()
                filteredDuration = recordedAudioDuration()
                assertTrue("Replacement recording is shorter than five seconds", filteredDuration >= "00:05")
                assertAudioFilterIsApplied()
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the replacement and immediately starts a new recording with the filter OFF") {
            pages.conversationViewPage.apply {
                sendRecordedAudioMessage()
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(false)
                tapRecordAudioButton()
                waitForRecordingTime("00:05")
                tapStopRecordingAudioButton()
            }
        }

        step("Then the preview recorded with the filter OFF lasts at least five seconds and plays to completion") {
            pages.conversationViewPage.apply {
                assertAudioRecordingReadyToSend()
                unfilteredDuration = recordedAudioDuration()
                assertTrue("Recording is shorter than five seconds", unfilteredDuration >= "00:05")
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the voice note recorded with the filter OFF") {
            pages.conversationViewPage.sendRecordedAudioMessage()
        }

        step("Then only the two replacement notes are present with their preview durations") {
            pages.conversationViewPage.assertAudioMessagesWithDurations(filteredDuration, unfilteredDuration)
        }

        step("And Member1 plays one sent voice note through to completion") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("And Member1 plays the other sent voice note through to completion") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage(1)
                assertAudioPlaybackCompletes(1)
            }
        }
    }

    @Suppress("LongMethod")
    @TestCaseId("TC-13088")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenActiveVoiceRecording_whenPressingBackAndUsingAnotherRecorder_thenMicrophoneIsReleasedAndDraftCanBeSent() {
        step("Given TeamOwner creates team AudioLeave") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "AudioLeave",
                "en_US",
                true,
                backendClient,
                context
            )
        }

        step("And TeamOwner configures MLS for AudioLeave") {
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "AudioLeave", backendClient)
        }

        step("And TeamOwner adds Member1 to AudioLeave") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "AudioLeave",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for TeamOwner and Member1") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And TeamOwner creates Conversation AudioLeave with Member1") {
            testServiceHelper.userCreatesMLSGroupConversation(
                "user1Name",
                "user2Name",
                "AudioLeave",
                "Device1"
            )
        }

        step("And Member1 is selected as the logged-in user") {
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(requireNotNull(member1))
        }

        step("And Member1 signs in to Staging and completes the login prompts") {
            pages.registrationPage.assertEmailWelcomePage()
            loginToStagingAs(requireNotNull(member1))
        }

        step("And Member1 opens Conversation AudioLeave with no voice notes") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("AudioLeave")
                clickGroupConversation("AudioLeave")
            }
            pages.conversationViewPage.assertAudioMessageNotVisible()
        }

        var recordingStartedAt = 0L
        var recordingSecondsBeforeLeaving = 0L

        step("When Member1 opens the recorder with the filter OFF and records for at least five seconds") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
                setAudioFilterEnabled(false)
                recordingStartedAt = SystemClock.elapsedRealtime()
                tapRecordAudioButton()
                waitForRecordingTime("00:05")
            }
        }

        step("And Member1 dismisses the recorder with one Android Back") {
            pages.conversationViewPage.dismissAudioPanelWithAndroidBack()
            recordingSecondsBeforeLeaving = (SystemClock.elapsedRealtime() - recordingStartedAt) / 1_000
        }

        step("Then another recorder app captures microphone audio and plays it after Member1 leaves Wire") {
            pages.audioRecorderPage.apply {
                open()
                recordAudioAndPlayToCompletion()
                close()
            }
            pages.commonAppPage.assertWireAppIsInForeground()
        }

        step("When Member1 opens the audio recorder again in Conversation AudioLeave") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                tapSharingOption("Audio")
            }
        }

        var preservedDuration = ""

        step("Then the stopped draft is preserved without recording the time spent in the other app") {
            pages.conversationViewPage.apply {
                assertAudioRecordingReadyToSend()
                assertAudioDurationBetween(5, recordingSecondsBeforeLeaving + 1)
                preservedDuration = recordedAudioDuration()
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }

        step("When Member1 sends the preserved voice note") {
            pages.conversationViewPage.sendRecordedAudioMessage()
        }

        step("Then Conversation AudioLeave contains exactly one matching voice note and it plays to completion") {
            pages.conversationViewPage.apply {
                assertSingleAudioMessageWithDuration(preservedDuration)
                clickPlayButtonOnAudioMessage()
                assertAudioPlaybackCompletes()
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12357")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenUserReceivesAudioFile_whenPlayingAndPausingAudioMessage_thenAudioPlaybackTimeIsUpdated() {
        step("Given There is a team owner with team Audio") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Audio",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Audio", backendClient)
        }

        step("And User TeamOwner adds user Member1 to team Audio with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Audio",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And User Member1 is me") {
            member1 = clientUserManager.findUserBy("user2Name", ClientUserManager.FindBy.NAME_ALIAS)
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation SendYourAudioHere with Member1 in team Audio") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "SendYourAudioHere",
                deviceName = "Device1"
            )
        }

        step("And I see welcome screen before login") {
            pages.registrationPage.apply {
                assertEmailWelcomePage()
            }
        }

        step("And I open staging deep link login flow") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I login as Member1") {
            pages.loginPage.apply {
                enterTeamMemberLoggingEmail(member1?.email ?: "")
                clickLoginButton()
                enterTeamMemberLoggingPassword(member1?.password ?: "")
                clickLoginButton()
            }
        }

        step("And I complete post-login permission and privacy prompts") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see conversation SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("SendYourAudioHere")
            }
        }

        step("And I tap on conversation name SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                clickGroupConversation("SendYourAudioHere")
            }
        }

        step("When User TeamOwner sends local audio file named test.m4a via device Device1 to group conversation SendYourAudioHere") {
            testServiceHelper.contactSendsLocalAudioConversation(
                context,
                "test.m4a",
                "user1Name",
                "Device1",
                "SendYourAudioHere"
            )
        }

        step("Then I see an audio file in the conversation view") {
            pages.conversationViewPage.apply {
                assertAudioMessageIsVisible()
            }
        }

        step("And I see the time played in the audio file is 00:00") {
            pages.conversationViewPage.apply {
                assertAudioTimeStartsAtZero()
            }
        }

        step("When I tap play button on the audio file") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage()
            }
        }

        step("And I wait for 10 seconds") {
            UiWaitUtils.waitFor(10.seconds)
        }

        step("And I tap pause button on the audio file") {
            pages.conversationViewPage.apply {
                clickPauseButtonOnAudioMessage()
            }
        }

        step("Then I see the time played in the audio file is not 00:00") {
            pages.conversationViewPage.apply {
                assertAudioTimeIsNotZeroAnymore()
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12358")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenUserRecordsAudioMessage_whenSendingRecordedAudioMessage_thenAudioFileIsVisibleInConversation() {
        step("Given There is a team owner with team Audio") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Audio",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Audio", backendClient)
        }

        step("And User TeamOwner adds user Member1 to team Audio with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Audio",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And User Member1 is me") {
            member1 = clientUserManager.findUserBy("user2Name", ClientUserManager.FindBy.NAME_ALIAS)
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation SendYourAudioHere with Member1 in team Audio") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "SendYourAudioHere",
                deviceName = "Device1"
            )
        }

        step("And I see welcome screen before login") {
            pages.registrationPage.apply {
                assertEmailWelcomePage()
            }
        }

        step("And I open staging deep link login flow") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I login as Member1") {
            pages.loginPage.apply {
                enterTeamMemberLoggingEmail(member1?.email ?: "")
                clickLoginButton()
                enterTeamMemberLoggingPassword(member1?.password ?: "")
                clickLoginButton()
            }
        }

        step("And I complete post-login permission and privacy prompts") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see conversation SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("SendYourAudioHere")
            }
        }

        step("And I tap on conversation name SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                clickGroupConversation("SendYourAudioHere")
            }
        }

        step("When I tap file sharing button") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
            }
        }

        step("And I tap on Attach Audio option") {
            pages.conversationViewPage.apply {
                tapSharingOption("Audio")
            }
        }

        step("And I tap on start recording audio button") {
            pages.conversationViewPage.apply {
                tapRecordAudioButton()
            }
        }

        step("And I wait for 5 seconds") {
            UiWaitUtils.waitFor(5.seconds)
        }

        step("And I tap on stop recording audio button") {
            pages.conversationViewPage.apply {
                tapStopRecordingAudioButton()
            }
        }

        step("Then I see that my audio message was recorded") {
            pages.conversationViewPage.apply {
                assertAudioMessageWasRecorded()
            }
        }

        step("When I send my recorded audio message") {
            pages.conversationViewPage.apply {
                sendRecordedAudioMessage()
            }
        }

        step("Then I see an audio file in the conversation view") {
            pages.conversationViewPage.apply {
                assertAudioMessageIsVisible()
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12359", "TC-12360")
    @Category("audioMessages", "regression", "RC")
    @Test
    fun givenUserRecordsLongAudioMessage_whenPlayingAndApplyingFilterBeforeSending_thenAudioFileIsVisibleInConversation() {
        step("Given There is a team owner with team Audio") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Audio",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Audio", backendClient)
        }

        step("And User TeamOwner adds user Member1 to team Audio with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Audio",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And User Member1 is me") {
            member1 = clientUserManager.findUserBy("user2Name", ClientUserManager.FindBy.NAME_ALIAS)
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation SendYourAudioHere with Member1 in team Audio") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "SendYourAudioHere",
                deviceName = "Device1"
            )
        }

        step("And I see welcome screen before login") {
            pages.registrationPage.apply {
                assertEmailWelcomePage()
            }
        }

        step("And I open staging deep link login flow") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I login as Member1") {
            pages.loginPage.apply {
                enterTeamMemberLoggingEmail(member1?.email ?: "")
                clickLoginButton()
                enterTeamMemberLoggingPassword(member1?.password ?: "")
                clickLoginButton()
            }
        }

        step("And I complete post-login permission and privacy prompts") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see conversation SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("SendYourAudioHere")
            }
        }

        step("And I tap on conversation name SendYourAudioHere in conversation list") {
            pages.conversationListPage.apply {
                clickGroupConversation("SendYourAudioHere")
            }
        }

        step("When I tap file sharing button") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
            }
        }

        step("And I tap on Attach Audio option") {
            pages.conversationViewPage.apply {
                tapSharingOption("Audio")
            }
        }

        step("And I tap on start recording audio button") {
            pages.conversationViewPage.apply {
                tapRecordAudioButton()
            }
        }

        step("And I wait for 10 seconds") {
            UiWaitUtils.waitFor(10.seconds)
        }

        step("And I tap on stop recording audio button") {
            pages.conversationViewPage.apply {
                tapStopRecordingAudioButton()
            }
        }

        step("Then I see that my audio message was recorded") {
            pages.conversationViewPage.apply {
                assertAudioMessageWasRecorded()
            }
        }

        step("When I tap on play button on recorded audio message") {
            pages.conversationViewPage.apply {
                clickPlayButtonOnAudioMessage()
            }
        }

        step("And I wait for 3 seconds") {
            UiWaitUtils.waitFor(3.seconds)
        }

        step("Then I see the time played in the audio file is not 00:00") {
            pages.conversationViewPage.apply {
                assertAudioTimeIsNotZeroAnymore()
            }
        }

        step("And I tap on pause button on recorded audio message") {
            pages.conversationViewPage.apply {
                clickPauseButtonOnAudioMessage()
            }
        }

        // TC-4084 - I want to apply an audio filter to my audio message before I send it

        step("When I tap on apply audio filter checkbox") {
            pages.conversationViewPage.apply {
                tapApplyAudioFilterCheckbox()
            }
        }

        step("Then I see audio filter is applied") {
            pages.conversationViewPage.apply {
                assertAudioFilterIsApplied()
            }
        }

        step("And I send my recorded audio message") {
            pages.conversationViewPage.apply {
                sendRecordedAudioMessage()
            }
        }

        step("And I see an audio file in the conversation view") {
            pages.conversationViewPage.apply {
                assertAudioMessageIsVisible()
            }
        }
    }

    // Shared staging login flow, including post-login prompts and the service notification wait.
    private fun loginToStagingAs(user: ClientUser) {
        pages.loginPage.apply {
            clickStagingDeepLink()
            clickProceedButtonOnDeeplinkOverlay()
            clickContinueButtonOnBackendConfigSuccess()
            enterUserIdentifier(requireNotNull(user.email))
            closeKeyboardIfOpened()
            clickLoginButton()
            enterUserPassword(requireNotNull(user.password))
            closeKeyboardIfOpened()
            clickLoginButton()
        }
        pages.registrationPage.apply {
            waitUntilLoginFlowIsCompleted()
            clickAllowNotificationButton()
            clickDeclineShareDataAlert()
        }
        pages.conversationListPage.waitUntilWireServiceNotificationDisappears()
    }
}
