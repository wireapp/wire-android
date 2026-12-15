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

import androidx.test.ext.junit.runners.AndroidJUnit4
import backendUtils.team.TeamRoles
import com.wire.android.tests.core.BaseUiTest
import com.wire.android.tests.support.UiAutomatorSetup
import com.wire.android.tests.support.tags.Category
import com.wire.android.tests.support.tags.TestCaseId
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import user.utils.ClientUser

@Suppress("LargeClass")
@RunWith(AndroidJUnit4::class)
class MessagingTests : BaseUiTest() {
    private lateinit var teamOwner: ClientUser
    private lateinit var member1: ClientUser
    private var wifiDisabledByTest = false

    @Before
    fun setUp() {
        initCommonTestHelpers()
        device = UiAutomatorSetup.start(UiAutomatorSetup.APP_ALPHA)
    }

    @After
    fun tearDown() {
        if (wifiDisabledByTest) {
            pages.commonAppPage.enableWifi()
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12533")
    @Category("regression", "RC", "messaging", "fdroid")
    @Test
    fun givenOneOnOneConversationWithTeamMember_whenIExchangeMessages_thenMessagesAreSentAndReceived() {
        step("Given There is a team owner TeamOwner with team Messaging") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Messaging",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Messaging", backendClient)
        }

        step("And User TeamOwner adds Member1 to team Messaging with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Messaging",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And User TeamOwner has 1:1 conversation with Member1 in team Messaging") {
            backendSetupHelper.userHas1on1ConversationInTeam(
                "user1Name",
                "user2Name",
                "Messaging"
            )
        }

        step("And User TeamOwner is me") {
            teamOwner = clientUserManager.findUserByNameOrNameAlias("user1Name")
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(teamOwner)
        }

        step("And User Member1 adds a new device Device1 with label Device1") {
            testServiceHelper.addDevice("user2Name", null, "Device1")
        }

        step("And I see email verification Welcome Page") {
            pages.registrationPage.assertEmailWelcomePage()
        }

        step("And I open staging backend deep link") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I enter a valid email and password to sign in") {
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner.email ?: "")
                clickLoginButton()
                assertUserLoginScreenVisible()
                enterTeamOwnerLoggingPassword(teamOwner.password ?: "")
                clickLoginButton()
            }
        }

        step("And I wait until I am fully logged in and decline share data alert") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see and open conversation Member1") {
            pages.conversationListPage.apply {
                assertConversationVisible(member1.name ?: "")
                tapConversationNameInConversationList(member1.name ?: "")
            }
        }

        step("When I send message Hello!") {
            pages.conversationViewPage.apply {
                typeMessageInInputField("Hello!")
                clickSendButton()
            }
        }

        step("Then I see message Hello! in current conversation") {
            pages.conversationViewPage.assertSentMessageIsVisibleInCurrentConversation("Hello!")
        }

        step("And User Member1 sends message Hello to you, too! to me via Device1") {
            testServiceHelper.userSendMessageToPersonalMlsConversation(
                "user2Name",
                "Hello to you, too!",
                "Device1",
                "user1Name"
            )
        }

        step("And I see message Hello to you, too! in current conversation") {
            pages.conversationViewPage.assertReceivedMessageIsVisibleInCurrentConversation("Hello to you, too!")
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12535")
    @Category("regression", "RC", "messaging")
    @Test
    fun givenOneOnOneConversationWithTeamMember_whenIExchangeVeryLongMessage_thenMessagesAreSentAndReceived() {
        step("Given There is a team owner TeamOwner with team Messaging") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Messaging",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Messaging", backendClient)
        }

        step("And User TeamOwner adds Member1 to team Messaging with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Messaging",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And User TeamOwner has 1:1 conversation with Member1 in team Messaging") {
            backendSetupHelper.userHas1on1ConversationInTeam(
                "user1Name",
                "user2Name",
                "Messaging"
            )
        }

        step("And User TeamOwner is me") {
            teamOwner = clientUserManager.findUserByNameOrNameAlias("user1Name")
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(teamOwner)
        }

        step("And User Member1 adds a new device Device1 with label Device1") {
            testServiceHelper.addDevice("user2Name", null, "Device1")
        }

        step("And I see email verification Welcome Page") {
            pages.registrationPage.assertEmailWelcomePage()
        }

        step("And I open staging backend deep link") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I enter a valid email and password to sign in") {
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner.email ?: "")
                clickLoginButton()
                assertUserLoginScreenVisible()
                enterTeamOwnerLoggingPassword(teamOwner.password ?: "")
                clickLoginButton()
            }
        }

        step("And I wait until I am fully logged in and decline share data alert") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see and open conversation Member1") {
            pages.conversationListPage.apply {
                assertConversationVisible(member1.name ?: "")
                tapConversationNameInConversationList(member1.name ?: "")
            }
        }

        step("When I send a generic message with 8000 characters") {
            pages.conversationViewPage.apply {
                typeMessageInInputField("Long message ".repeat(667).take(8000))
                clickSendButton()
            }
        }

        step("Then I see a message is displayed in the conversation view") {
            pages.conversationViewPage.assertMessageIsDisplayedInConversationView()
        }

        step("When User Member1 sends message Hello! to me via Device1") {
            testServiceHelper.userSendMessageToPersonalMlsConversation(
                "user2Name",
                "Hello!",
                "Device1",
                "user1Name"
            )
        }

        step("Then I see message Hello! in current conversation") {
            pages.conversationViewPage.assertReceivedMessageIsVisibleInCurrentConversation("Hello!")
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12534")
    @Category("regression", "RC", "messaging")
    @Test
    fun givenGroupConversationWithTeamMember_whenIExchangeVeryLongMessage_thenMessagesAreSentAndReceived() {
        step("Given There is a team owner TeamOwner with team Messaging") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Messaging",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Messaging", backendClient)
        }

        step("And User TeamOwner adds Member1 to team Messaging with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Messaging",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation LongMessage with Member1 in team Messaging") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "LongMessage",
                deviceName = "Device1"
            )
        }

        step("And User TeamOwner is me") {
            teamOwner = clientUserManager.findUserByNameOrNameAlias("user1Name")
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(teamOwner)
        }

        step("And I see email verification Welcome Page") {
            pages.registrationPage.assertEmailWelcomePage()
        }

        step("And I open staging backend deep link") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I enter a valid email and password to sign in") {
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner.email ?: "")
                clickLoginButton()
                assertUserLoginScreenVisible()
                enterTeamOwnerLoggingPassword(teamOwner.password ?: "")
                clickLoginButton()
            }
        }

        step("And I wait until I am fully logged in and decline share data alert") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see and open group conversation LongMessage") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("LongMessage")
                tapConversationNameInConversationList("LongMessage")
            }
        }

        step("When I send a generic message with 8000 characters") {
            pages.conversationViewPage.apply {
                typeMessageInInputField("Long message ".repeat(667).take(8000))
                clickSendButton()
            }
        }

        step("Then I see a message is displayed in the conversation view") {
            pages.conversationViewPage.assertMessageIsDisplayedInConversationView()
        }

        step("When User Member1 sends message Hello! to group conversation LongMessage via Device1") {
            testServiceHelper.userSendMessageToConversation(
                "user2Name",
                "Hello!",
                "Device1",
                "LongMessage"
            )
        }

        step("Then I see message Hello! in current conversation") {
            pages.conversationViewPage.assertReceivedMessageIsVisibleInCurrentConversation("Hello!")
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12536")
    @Category("regression", "RC", "messaging")
    @Test
    fun givenGroupConversation_whenISendMessageLongerThan8000Characters_thenMessageIsNotSent() {
        step("Given There is a team owner TeamOwner with team Messaging") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Messaging",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Messaging", backendClient)
        }

        step("And User TeamOwner adds Member1 to team Messaging with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Messaging",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation LongMessage with Member1 in team Messaging") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "LongMessage",
                deviceName = "Device1"
            )
        }

        step("And User TeamOwner is me") {
            teamOwner = clientUserManager.findUserByNameOrNameAlias("user1Name")
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(teamOwner)
        }

        step("And I see email verification Welcome Page") {
            pages.registrationPage.assertEmailWelcomePage()
        }

        step("And I open staging backend deep link") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I enter a valid email and password to sign in") {
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner.email ?: "")
                clickLoginButton()
                assertUserLoginScreenVisible()
                enterTeamOwnerLoggingPassword(teamOwner.password ?: "")
                clickLoginButton()
            }
        }

        step("And I wait until I am fully logged in and decline share data alert") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see and open group conversation LongMessage") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("LongMessage")
                tapConversationNameInConversationList("LongMessage")
            }
        }

        step("When I try to send a generic message with 8002 characters") {
            pages.conversationViewPage.apply {
                typeMessageInInputField("Long message ".repeat(667).take(8002))
                clickSendButton()
            }
        }

        step("Then I do not see the 8002-character message in the conversation view") {
            pages.conversationViewPage.assertTextMessageNotVisibleInCurrentConversation(
                "Long message ".repeat(667).take(8002)
            )
        }

        step("When User Member1 sends message Hello! to group conversation LongMessage via Device1") {
            testServiceHelper.userSendMessageToConversation(
                "user2Name",
                "Hello!",
                "Device1",
                "LongMessage"
            )
        }

        step("Then I see message Hello! in current conversation") {
            pages.conversationViewPage.assertReceivedMessageIsVisibleInCurrentConversation("Hello!")
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    @TestCaseId("TC-12538", "TC-12537")
    @Category("regression", "RC", "messaging")
    @Test
    fun givenDeviceIsOffline_whenISendAMessageAndReconnect_thenTheMessageIsSentAutomatically() {
        step("Given There is a team owner TeamOwner with team Messaging") {
            backendSetupHelper.createTeamOwnerByAlias(
                "user1Name",
                "Messaging",
                "en_US",
                true,
                backendClient,
                context
            )
            backendSetupHelper.userConfiguresMLSForTeam("user1Name", "Messaging", backendClient)
        }

        step("And User TeamOwner adds Member1 to team Messaging with role Member") {
            backendSetupHelper.userXAddsUsersToTeam(
                "user1Name",
                "user2Name",
                "Messaging",
                TeamRoles.Member,
                backendClient,
                context,
                true
            )
        }

        step("And MLS devices are registered for all participants") {
            testServiceHelper.apply {
                addDevice("user1Name", null, "Device1")
                addDevice("user2Name", null, "Device1")
            }
        }

        step("And User TeamOwner creates MLS group conversation GoingOffline with Member1 in team Messaging") {
            testServiceHelper.userCreatesMLSGroupConversation(
                ownerAlias = "user1Name",
                participantAliases = "user2Name",
                conversationName = "GoingOffline",
                deviceName = "Device1"
            )
        }

        step("And User TeamOwner is me") {
            teamOwner = clientUserManager.findUserByNameOrNameAlias("user1Name")
            member1 = clientUserManager.findUserByNameOrNameAlias("user2Name")
            clientUserManager.setSelfUser(teamOwner)
        }

        step("And I see email verification Welcome Page") {
            pages.registrationPage.assertEmailWelcomePage()
        }

        step("And I open staging backend deep link") {
            pages.loginPage.apply {
                clickStagingDeepLink()
                clickProceedButtonOnDeeplinkOverlay()
                clickContinueButtonOnBackendConfigSuccess()
            }
        }

        step("And I enter a valid email and password to sign in") {
            pages.loginPage.apply {
                enterTeamOwnerLoggingEmail(teamOwner.email ?: "")
                clickLoginButton()
                assertUserLoginScreenVisible()
                enterTeamOwnerLoggingPassword(teamOwner.password ?: "")
                clickLoginButton()
            }
        }

        step("And I wait until I am fully logged in and decline share data alert") {
            pages.registrationPage.apply {
                waitUntilLoginFlowIsCompleted()
                clickAllowNotificationButton()
                clickDeclineShareDataAlert()
            }
        }

        step("And I see and open group conversation GoingOffline") {
            pages.conversationListPage.apply {
                assertGroupConversationVisible("GoingOffline")
                tapConversationNameInConversationList("GoingOffline")
            }
        }

        step("And Member1 sends Ready to go offline. to the GoingOffline Conversation via Device1") {
            testServiceHelper.userSendMessageToConversation(
                "user2Name",
                "Ready to go offline.",
                "Device1",
                "GoingOffline"
            )
        }

        step("And TeamOwner sees Ready to go offline. in the GoingOffline Conversation") {
            pages.conversationViewPage.assertReceivedMessageIsVisibleInCurrentConversation("Ready to go offline.")
        }

        // TC-12538: The Conversation shows the offline notice and keeps the message queued.
        step("When TeamOwner disables Wi-Fi on the device") {
            wifiDisabledByTest = true
            pages.commonAppPage.disableWifi()
        }

        step("Then TeamOwner sees the offline notice in the GoingOffline Conversation") {
            pages.conversationViewPage.assertSystemMessageVisible(
                "You are offline. Your messages will be sent once you are online again."
            )
        }

        step("When TeamOwner sends message Going offline is healthy from time to time. while offline") {
            pages.conversationViewPage.apply {
                typeMessageInInputField("Going offline is healthy from time to time.")
                clickSendButton()
            }
        }

        step("Then Wire posts the Waiting for connection notification") {
            pages.notificationsPage.assertWaitingForConnectionNotificationPosted()
        }

        step("And any Waiting for connection pop-up clears from the Conversation") {
            pages.notificationsPage.waitUntilWaitingForConnectionPopUpDisappears()
        }

        step("And the outgoing message is visible in the Conversation while the device is offline") {
            pages.conversationViewPage.apply {
                assertOutgoingTextMessageVisible("Going offline is healthy from time to time.")
                assertSystemMessageVisible("You are offline. Your messages will be sent once you are online again.")
            }
        }

        // TC-12537: The queued message reaches Member1 automatically when connectivity returns.
        step("When TeamOwner enables Wi-Fi on the device") {
            pages.commonAppPage.enableWifi()
        }

        step("Then Wire posts the Sending messages notification") {
            pages.notificationsPage.assertSendingMessagesNotificationPosted()
        }

        step("And TeamOwner waits for Wi-Fi and the Conversation to reconnect") {
            pages.commonAppPage.waitUntilWifiIsEnabled()
            pages.conversationListPage.apply {
                waitUntilWaitingForNetworkIsInvisible()
                waitUntilDecryptingMessagesBannerIsInvisible()
            }
            wifiDisabledByTest = false
        }

        step("Then Member1 receives the queued message in the GoingOffline Conversation") {
            testServiceHelper.assertMessageReceivedInGroupConversation(
                receiverAlias = "user2Name",
                deviceName = "Device1",
                conversationName = "GoingOffline",
                message = "Going offline is healthy from time to time."
            )
        }

        step("And TeamOwner no longer sees the offline notice in the Conversation") {
            pages.conversationViewPage.assertSystemMessageNotVisible(
                "You are offline. Your messages will be sent once you are online again."
            )
        }
    }
}
