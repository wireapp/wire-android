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
package com.wire.android.tests.core.criticalFlows

import QrCodeTestUtils.createQrImageInDeviceDownloadsFolder
import androidx.test.ext.junit.runners.AndroidJUnit4
import backendUtils.team.TeamRoles
import com.wire.android.tests.core.BaseCallUiTest
import com.wire.android.tests.support.UiAutomatorSetup
import com.wire.android.tests.support.tags.Category
import com.wire.android.tests.support.tags.Tag
import com.wire.android.tests.support.tags.TestCaseId
import deleteDownloadedFilesContaining
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import user.usermanager.ClientUserManager
import user.utils.ClientUser

@RunWith(AndroidJUnit4::class)
class GroupCallChat : BaseCallUiTest() {
    private var teamOwner: ClientUser? = null

    @Before
    fun setUp() {
        initCommonTestHelpers()
        device = UiAutomatorSetup.start(UiAutomatorSetup.APP_ALPHA)
        initCallTestHelpers()
    }

    @After
    fun tearDown() {
        deleteDownloadedFilesContaining("my-test-qr.png")
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12689")
    @Category("criticalFlow")
    @Tag(key = "criticalFlow", value = "groupCallChat")
    @Test
    fun givenIStartGroupCall_whenParticipantShareMessageFileAndLocation_thenAllVisibleAndCallContinues() {
        step("Prepare team via backend (owner + members + conversation)") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "WeLikeCalling",
                "en_US",
                true,
                backendClient,
                context
            )
            teamOwner = clientUserManager.findUserBy("user1Name", ClientUserManager.FindBy.NAME_ALIAS)

            backendSetupHelper.userConfiguresMLSForTeam(
                "user1Name",
                "WeLikeCalling",
                backendClient
            )

            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name,user3Name",
                "WeLikeCalling",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )

            testServiceHelper.apply {
                listOf("user1Name", "user2Name", "user3Name").forEach { user ->
                    addDevice(user, null, "Device1")
                }

                userCreatesMLSGroupConversation(
                    ownerAlias = "user1Name",
                    participantAliases = "user2Name,user3Name",
                    conversationName = "GroupCallChat",
                    deviceName = "Device1"
                )
            }
        }

        step("Enable conference calling & start browser instances for participants") {
            runBlocking {
                callHelper.enableConferenceCallingFeatureViaBackdoorTeam(
                    "user1Name",
                    "WeLikeCalling"
                )
                callHelper.userXStartsInstance(
                    "user2Name, user3Name",
                    "Chrome"
                )
            }
        }
        step("Login as team owner in Android app") {
            pages.registrationPage.apply {
                assertEmailWelcomePage()
            }
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner?.email ?: "")
                clickLoginButton()
                enterTeamOwnerLoggingPassword(teamOwner?.password ?: "")
                clickLoginButton()
            }
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }
        step("Open GroupCallChat conversation") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("GroupCallChat")
                clickGroupConversation("GroupCallChat")
            }
        }

        step("Prepare participants to auto-accept next incoming call") {
            runBlocking {
                callHelper.userXAcceptsNextIncomingCallAutomatically("user2Name, user3Name")
            }
        }

        step("Wait until Wire service notification disappears") {
            pages.conversationListPage.waitUntilWireServiceNotificationDisappears()
        }

        step("Start group call from GroupCallChats conversation") {
            pages.conversationViewPage.apply {
                iTapStartCallButton()
            }
        }

        step("Verify group call is active and participants joined") {
            runBlocking {
                callHelper.userVerifiesCallStatusToUserY(
                    "user2Name, user3Name",
                    "active",
                    90
                )
            }
            pages.callingPage.apply {
                iSeeOngoingGroupCall()
            }
            callHelper.iSeeParticipantsInGroupCall("user2Name, user3Name")
        }

        step("Unmute participants and verify audio is sent & received") {
            runBlocking {
                val callParticipants =
                    clientUserManager.splitAliases("user2Name, user3Name")
                callingManager.unmuteMicrophone(callParticipants)

                val callParticipantsAudio =
                    clientUserManager.splitAliases("user2Name, user3Name")
                callingManager.verifySendAndReceiveAudio(callParticipantsAudio)
            }
        }
        step("Minimise ongoing group call") {
            pages.callingPage.apply {
                iMinimiseOngoingCall()
            }
        }
        step("Participant sends a message to the group conversation") {
            testServiceHelper.apply {
                userSendMessageToConversation(
                    "user2Name",
                    "Hello Friends",
                    "Device1",
                    "GroupCallChat"
                )
            }
        }
        step("Verify message is visible in conversation") {
            pages.conversationViewPage.apply {
                assertReceivedMessageIsVisibleInCurrentConversation("Hello Friends")
            }
        }
        step("Share QR code file in conversation and verify it is sent") {
            pages.conversationViewPage.apply {
                iTapFileSharingButton()
                assertSharingOptionVisible("File")
                assertSharingOptionVisible("Gallery")
                assertSharingOptionVisible("Camera")
                assertSharingOptionVisible("Video")
                assertSharingOptionVisible("Audio")
                assertSharingOptionVisible("Location")
                createQrImageInDeviceDownloadsFolder("my-test-qr")
                tapSharingOption("File")
            }
            pages.documentsUIPage.apply {
                iSeeQrCodeImage()
                iOpenDisplayedQrCodeImage()
                iTapSendButtonOnPreviewImage()
            }

            pages.conversationViewPage.apply {
                iSeeSentQrCodeImageInCurrentConversation()
            }
        }
        step("User shares default location to group conversation while the call continues") {
            testServiceHelper.userXSharesLocationTo(
                "user3Name",
                "GroupCallChat",
                "Device1"
            )

            pages.conversationViewPage.apply {
                iSeeLocationMapContainer()
            }

            pages.callingPage.apply {
                iRestoreOngoingCall()
                iSeeOngoingGroupCall()
            }
            callHelper.iSeeParticipantsInGroupCall("user2Name, user3Name")
        }

        step("And I hang up and wait for the group call screen to close") {
            pages.callingPage.apply {
                iTapOnHangUpButton()
                iDoNotSeeOngoingGroupCall()
            }
        }
    }
}
