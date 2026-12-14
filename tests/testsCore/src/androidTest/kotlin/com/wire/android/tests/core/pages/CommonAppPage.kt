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
package com.wire.android.tests.core.pages

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.wire.android.tests.support.UiAutomatorSetup
import org.junit.Assert.assertTrue
import uiautomatorutils.UiSelectorParams
import uiautomatorutils.UiWaitUtils
import java.util.regex.Pattern
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class CommonAppPage(private val device: UiDevice) {
    private val teamSettingsChangedAlert = UiSelectorParams(textContains = "Team Settings Changed")
    private val accountUsedOnAnotherDeviceAlert = UiSelectorParams(text = "Your account was used on")
    private val manageDevicesButton = UiSelectorParams(text = "Manage Devices")
    private val switchAccountButton = UiSelectorParams(text = "Switch Account")
    private val removedDeviceDialogTitle = UiSelectorParams(text = "Removed Device")
    private val deletedAccountDialogTitle = UiSelectorParams(text = "Deleted account")
    private val wireEnterpriseAlert = UiSelectorParams(textContains = "Wire Enterprise")
    private val learnMoreWireEnterpriseLink = UiSelectorParams(textContains = "Learn more about Wire")
    private val upgradeNowButton = UiSelectorParams(text = "Upgrade now")
    private val okButton = UiSelectorParams(text = "OK")
    private val cancelButton = UiSelectorParams(text = "Cancel")
    private val closeWebPageButton = UiSelectorParams(description = "Close tab")
    private val joinConversationDialogTitle = UiSelectorParams(text = "Join conversation?")
    private val unableToJoinConversationDialogTitle = UiSelectorParams(text = "Unable to join conversation")
    private val joinConversationButton = UiSelectorParams(text = "Join")
    private val joinConversationPasswordField = UiSelectorParams(className = "android.widget.EditText")
    private val invalidPasswordError = UiSelectorParams(text = "Invalid password")

    private fun teamSettingsChangedAlertSubtext(text: String) = UiSelectorParams(textContains = text)
    private fun secondAccountUsedOnAnotherDeviceAlert(accountName: String) =
        UiSelectorParams(textContains = "Your account “$accountName")

    private fun wireEnterpriseAlertText(text: String) = UiSelectorParams(textContains = text)

    fun assertTeamSettingsChangedAlertVisible(): CommonAppPage {
        val alert = UiWaitUtils.waitElement(teamSettingsChangedAlert)
        assertTrue("Team settings changed alert is not visible", !alert.visibleBounds.isEmpty)
        return this
    }

    fun assertTeamSettingsChangedAlertSubtextVisible(text: String): CommonAppPage {
        val subtext = UiWaitUtils.waitElement(teamSettingsChangedAlertSubtext(text))
        assertTrue("Team settings changed alert subtext is not visible", !subtext.visibleBounds.isEmpty)
        return this
    }

    fun assertWireEnterpriseAlertVisible(): CommonAppPage {
        val alert = UiWaitUtils.waitElement(wireEnterpriseAlert)
        assertTrue("Wire Enterprise alert is not visible", !alert.visibleBounds.isEmpty)
        return this
    }

    fun assertWireEnterpriseAlertTextVisible(text: String): CommonAppPage {
        val alertText = UiWaitUtils.waitElement(wireEnterpriseAlertText(text))
        assertTrue("Wire Enterprise alert text is not visible", !alertText.visibleBounds.isEmpty)
        return this
    }

    fun tapLearnMoreWireEnterpriseLink(): CommonAppPage {
        UiWaitUtils.waitElement(learnMoreWireEnterpriseLink).click()
        return this
    }

    fun tapUpgradeNowButtonOnEnterpriseAlert(): CommonAppPage {
        UiWaitUtils.waitElement(upgradeNowButton).click()
        return this
    }

    fun assertAccountUsedOnAnotherDeviceAlertVisible(): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = accountUsedOnAnotherDeviceAlert,
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Account used on another device alert is not visible"
        )
        return this
    }

    fun assertSecondAccountUsedOnAnotherDeviceAlertVisible(accountName: String): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = secondAccountUsedOnAnotherDeviceAlert(accountName),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Account used on another device alert for '$accountName' is not visible"
        )
        return this
    }

    fun assertAddedDeviceAlertSubtextVisible(expectedSubtext: String): CommonAppPage {
        val subtext = UiWaitUtils.waitElement(
            UiSelectorParams(textContains = expectedSubtext),
            timeout = UiWaitUtils.SHORT_TIMEOUT
        )
        assertTrue("Added device alert subtext is not visible", !subtext.visibleBounds.isEmpty)
        return this
    }

    fun tapManageDevicesButton(): CommonAppPage {
        UiWaitUtils.waitElement(manageDevicesButton).click()
        return this
    }

    fun tapSwitchAccountButton(): CommonAppPage {
        UiWaitUtils.waitElement(switchAccountButton).click()
        return this
    }

    fun tapOkButtonOnAlert(): CommonAppPage {
        UiWaitUtils.waitElement(okButton).click()
        device.waitForIdle()
        return this
    }

    fun tapCancelButtonOnAlert(): CommonAppPage {
        UiWaitUtils.waitElement(cancelButton).click()
        device.waitForIdle()
        return this
    }

    fun assertRemovedDeviceDialogVisible(): CommonAppPage {
        val dialog = UiWaitUtils.waitElement(removedDeviceDialogTitle)
        assertTrue("Removed Device dialog is not visible", !dialog.visibleBounds.isEmpty)
        return this
    }

    fun assertRemovedDeviceDialogSubtextVisible(expectedSubtext: String): CommonAppPage {
        val subtext = UiWaitUtils.waitElement(
            UiSelectorParams(textContains = expectedSubtext),
            timeout = UiWaitUtils.SHORT_WAIT
        )
        assertTrue("Removed Device dialog subtext is not visible", !subtext.visibleBounds.isEmpty)
        return this
    }

    fun confirmRemovedDeviceDialog(): CommonAppPage = tapOkButtonOnAlert()

    fun assertDeletedAccountDialogVisible(): CommonAppPage {
        val dialog = UiWaitUtils.waitElement(deletedAccountDialogTitle)
        assertTrue("Deleted account dialog is not visible", !dialog.visibleBounds.isEmpty)
        return this
    }

    fun assertDeletedAccountDialogSubtextVisible(expectedSubtext: String): CommonAppPage {
        val subtext = UiWaitUtils.waitElement(
            UiSelectorParams(textContains = expectedSubtext),
            timeout = UiWaitUtils.SHORT_WAIT
        )
        assertTrue("Deleted account dialog subtext is not visible", !subtext.visibleBounds.isEmpty)
        return this
    }

    fun confirmDeletedAccountDialog(): CommonAppPage = tapOkButtonOnAlert()

    fun assertWireAppIsNotInForeground(): CommonAppPage {
        val wireAppIsNotInForeground = UiWaitUtils.retryUntilTimeout(
            timeout = UiWaitUtils.SHORT_WAIT,
            pollingInterval = UiWaitUtils.POLLING_FAST
        ) {
            device.currentPackageName != UiAutomatorSetup.appPackage
        }
        assertTrue(
            "Wire app is still in foreground: ${device.currentPackageName}",
            wireAppIsNotInForeground
        )
        return this
    }

    @Suppress("MagicNumber")
    fun swipeWireAppAwayFromBackground(): CommonAppPage {
        // Enter Recents from Home so Samsung focuses Wire instead of the previously used app.
        device.pressHome()
        assertWireAppIsNotInForeground()
        device.pressRecentApps()
        device.waitForIdle()
        val packageManager = InstrumentationRegistry.getInstrumentation().context.packageManager
        val appName = packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(UiAutomatorSetup.appPackage, 0)
        ).toString()
        // MIUI adds lock state to the task description, for example "Wire Alpha,Unlocked".
        val miuiTitle = UiSelectorParams(resourceId = "com.miui.home:id/title", text = appName)
        val standardCard = UiSelectorParams(description = appName)
        val label = requireNotNull(
            UiWaitUtils.waitAnyVisible(listOf(miuiTitle, standardCard), timeout = UiWaitUtils.SHORT_TIMEOUT)
        ) { "Recent-apps card for $appName is not visible" }
        val cardDescription = Pattern.compile(Pattern.quote(appName) + "(?:,.*)?")
        val wireAppCard = requireNotNull(
            generateSequence(label) { it.parent }.firstOrNull {
                it.contentDescription?.let { description -> cardDescription.matcher(description).matches() } == true
            }
        ) { "Recent-apps card for $appName is not accessible" }
        val wireApp = By.desc(cardDescription)
        val cardBounds = wireAppCard.visibleBounds
        device.executeShellCommand(
            "input touchscreen swipe ${cardBounds.centerX()} " +
                "${cardBounds.bottom - cardBounds.height() / 4} " +
                "${cardBounds.centerX()} 0 200"
        )
        UiWaitUtils.waitUntilGoneOrThrow(
            selector = wireApp,
            timeout = UiWaitUtils.SHORT_WAIT,
            errorMessage = "Wire app is still running in the background"
        )
        device.pressBack()
        return this
    }

    fun restartWireApp(): CommonAppPage {
        device.executeShellCommand(
            "am start -n ${UiAutomatorSetup.appPackage}/com.wire.android.ui.WireActivity"
        )
        return this
    }

    fun forceStopWireApp(): CommonAppPage {
        device.executeShellCommand("am force-stop ${UiAutomatorSetup.appPackage}")
        return this
    }

    fun disableMobileData(): CommonAppPage {
        device.executeShellCommand("svc data disable")
        return this
    }

    fun enableMobileData(): CommonAppPage {
        device.executeShellCommand("svc data enable")
        return this
    }

    fun assertDeviceHasNoNetworkConnection(): CommonAppPage {
        val connectivity = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(ConnectivityManager::class.java)
        // Radio shutdown is asynchronous on real devices.
        val disconnected = UiWaitUtils.retryUntilTimeout(UiWaitUtils.SHORT_TIMEOUT) {
            connectivity.activeNetwork == null
        }
        assertTrue("The device still has an active network connection", disconnected)
        return this
    }

    fun assertDeviceHasNetworkConnection(): CommonAppPage {
        val connectivity = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(ConnectivityManager::class.java)
        // A phone can need another Wi-Fi association attempt after the radio is enabled.
        val connected = UiWaitUtils.retryUntilTimeout(UiWaitUtils.VERY_LONG_TIMEOUT) {
            connectivity.activeNetwork != null
        }
        assertTrue("The device has no active network connection", connected)
        return this
    }

    fun assertWireAppIsInForeground(): CommonAppPage {
        val wireAppIsInForeground = UiWaitUtils.retryUntilTimeout(
            timeout = UiWaitUtils.SHORT_WAIT,
            pollingInterval = UiWaitUtils.POLLING_FAST
        ) {
            device.currentPackageName == UiAutomatorSetup.appPackage
        }
        assertTrue(
            "Wire app is not in foreground: ${device.currentPackageName}",
            wireAppIsInForeground
        )
        return this
    }

    fun closeWebPage(): CommonAppPage {
        UiWaitUtils.waitElement(
            closeWebPageButton,
            timeout = UiWaitUtils.SHORT_WAIT
        ).click()
        return this
    }

    fun openDeepLink(deepLinkUrl: String): CommonAppPage {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse(deepLinkUrl)
            setPackage(UiAutomatorSetup.appPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return this
    }

    fun assertJoinConversationAlertVisible(): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = joinConversationDialogTitle,
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Join conversation alert is not visible"
        )
        return this
    }

    fun assertJoinConversationAlertTextVisible(text: String): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = UiSelectorParams(textContains = text),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Join conversation alert text '$text' is not visible"
        )
        return this
    }

    fun assertUnableToJoinConversationAlertVisible(): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = unableToJoinConversationDialogTitle,
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Unable to join conversation alert is not visible"
        )
        return this
    }

    fun assertUnableToJoinConversationAlertTextVisible(text: String): CommonAppPage {
        UiWaitUtils.waitUntilVisibleOrThrow(
            params = UiSelectorParams(textContains = text),
            timeout = UiWaitUtils.SHORT_TIMEOUT,
            errorMessage = "Unable to join conversation alert text '$text' is not visible"
        )
        return this
    }

    fun tapJoinConversationButton(): CommonAppPage {
        UiWaitUtils.waitElement(joinConversationButton).click()
        return this
    }

    fun enterJoinConversationPassword(password: String?): CommonAppPage {
        val passwordField = UiWaitUtils.waitElement(joinConversationPasswordField)
        passwordField.click()
        passwordField.text = password
        return this
    }

    fun assertInvalidPasswordErrorVisible(): CommonAppPage {
        UiWaitUtils.waitElement(invalidPasswordError)
        return this
    }

    fun disableWifi(): CommonAppPage {
        device.executeShellCommand("svc wifi disable")
        return this
    }

    fun enableWifi(): CommonAppPage {
        device.executeShellCommand("svc wifi enable")
        return this
    }

    /**
     * Requests a scan after enabling the radio so saved networks can reconnect promptly.
     * MIUI can otherwise defer its automatic scan for over 30 seconds.
     * Connection readiness remains a separate assertion.
     */
    fun enableWifiAndScanForNetworks(): CommonAppPage {
        enableWifi()
        val enabled = UiWaitUtils.retryUntilTimeout(UiWaitUtils.SHORT_TIMEOUT) {
            device.executeShellCommand("cmd wifi status").startsWith("Wifi is enabled")
        }
        assertTrue("The Wi-Fi radio did not enable", enabled)
        device.executeShellCommand("cmd wifi start-scan")
        return this
    }

    fun waitUntilWifiIsEnabled(timeout: Duration = 10.seconds): CommonAppPage {
        val wifiEnabled = UiWaitUtils.retryUntilTimeout(timeout) {
            val wifiStatus = device.executeShellCommand("cmd wifi status")
            wifiStatus.contains("Wifi is enabled") && wifiStatus.contains("Wifi is connected")
        }
        assertTrue("Wi-Fi was not connected within ${timeout.inWholeSeconds} seconds", wifiEnabled)
        return this
    }
}
