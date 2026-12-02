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

import androidx.test.uiautomator.UiDevice

class AllPages(val device: UiDevice) {
    val commonAppPage = CommonAppPage(device)
    val registrationPage = RegistrationPage(device)
    val loginPage = LoginPage(device)
    val settingsPage = SettingsPage(device)
    val devicesPage = DevicesPage(device)
    val backupPage = BackupPage(device)
    val appLockPage = AppLockPage(device)
    val archivePage = ArchivePage(device)
    val unconnectedUserProfilePage = UnconnectedUserProfilePage(device)

    val connectedUserProfilePage = ConnectedUserProfilePage(device)

    val conversationListPage = ConversationListPage(device)

    val conversationViewPage = ConversationViewPage(device)
    val audioRecorderPage = AudioRecorderPage(device)

    val messageDetailsPage = MessageDetailsPage(device)

    val notificationsPage = NotificationsPage(device)

    val groupConversationDetailsPage = GroupConversationDetailsPage(device)

    val groupAccessOptionsPage = GroupAccessOptionsPage(device)

    val searchPage = SearchPage(device)

    val ssoPage = SSOPage(device)

    val chromePage = ChromePage(device)

    val teamCreationPage = TeamCreationPage(device)

    val createNewGroupPage = CreateNewGroupPage(device)

    val selfUserProfilePage = SelfUserProfilePage(device)
    val profileQrCodePage = ProfileQrCodePage(device)
    val profileShareReceiverPage = ProfileShareReceiverPage(device)
    val callingPage = CallingPage(device)

    val wireDrivePage = WireDrivePage(device)
    val pdfViewerPage = PdfViewerPage(device)
    val pdfShareReceiverPage = PdfShareReceiverPage(device)

    val driveMediaPlayerPage = DriveMediaPlayerPage(device)

    val driveImageViewerPage = DriveImageViewerPage(device)

    val documentEditorPage = DocumentEditorPage(device)

    val importMediaPage = ImportMediaPage(device)

    val documentsUIPage = DocumentsUIPage(device)

    val meetingsPage = MeetingsPage(device)

    val scheduleMeetingPage = ScheduleMeetingPage(device)
}
