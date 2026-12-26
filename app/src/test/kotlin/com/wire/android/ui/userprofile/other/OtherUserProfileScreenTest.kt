/*
 * Wire
 * Copyright (C) 2024 Wire Swiss GmbH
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
package com.wire.android.ui.userprofile.other

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.wire.android.ui.WireTestTheme
import com.wire.android.ui.common.connection.CONNECTION_ACTION_BUTTONS_TEST_TAG
import com.wire.android.ui.home.conversationslist.model.Membership
import com.wire.android.ui.userprofile.other.OtherUserStubs.provideState
import com.wire.kalium.logic.data.user.ContactStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OtherUserProfileScreenTest {
    @get:Rule
    val composeTestRule by lazy { createComposeRule() }

    @Test
    fun pendingProfileExplainsOnboardingAndDisablesConversationAction() {
        var conversationOpened = false
        composeTestRule.setContent {
            WireTestTheme {
                androidx.compose.foundation.layout.Column {
                    OnboardingPendingInfo()
                    ContentFooter(
                        state = provideState().copy(contactStatus = ContactStatus.NON_CONTACTABLE),
                        onOpenConversation = { conversationOpened = true }
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Onboarding pending").assertExists()
        composeTestRule.onNodeWithText(
            "You can start a conversation with this team member once they are fully onboarded."
        ).assertExists()
        composeTestRule.onNodeWithTag(CONNECTION_ACTION_BUTTONS_TEST_TAG).assertIsNotEnabled().performClick()
        assertFalse(conversationOpened)
    }

    @Test
    fun givenOtherUserProfileFooter_ShouldNotShowConnectButtonForTempUsers() = runTest {
        composeTestRule.setContent {
            WireTestTheme {
                ContentFooter(
                    state = provideState(withExpireAt = Instant.DISTANT_FUTURE.toEpochMilliseconds()),
                )
            }
        }

        composeTestRule.onNodeWithTag(CONNECTION_ACTION_BUTTONS_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun givenOtherUserProfileFooter_ShouldNotShowConnectButtonForUsersWithoutMetadata() = runTest {
        composeTestRule.setContent {
            WireTestTheme {
                ContentFooter(
                    state = provideState(withUserName = "", withFullName = ""),
                )
            }
        }

        composeTestRule.onNodeWithTag(CONNECTION_ACTION_BUTTONS_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun givenOtherUserProfileFooter_ShouldNotShowConnectButtonForServices() = runTest {
        composeTestRule.setContent {
            WireTestTheme {
                ContentFooter(
                    state = provideState(withMembership = Membership.Service),
                )
            }
        }

        composeTestRule.onNodeWithTag(CONNECTION_ACTION_BUTTONS_TEST_TAG).assertDoesNotExist()
    }
}
