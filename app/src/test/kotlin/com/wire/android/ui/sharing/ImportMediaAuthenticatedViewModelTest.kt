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
package com.wire.android.ui.sharing

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.paging.PagingData
import app.cash.turbine.test
import com.wire.android.config.CoroutineTestExtension
import com.wire.android.config.SnapshotExtension
import com.wire.android.config.TestDispatcherProvider
import com.wire.android.config.mockUri
import com.wire.android.framework.TestConversationItem
import com.wire.android.framework.TestUser
import com.wire.android.ui.home.conversations.model.AssetBundle
import com.wire.android.ui.home.conversations.usecase.GetConversationsFromSearchUseCase
import com.wire.android.ui.home.conversations.usecase.HandleUriAssetUseCase
import com.wire.kalium.common.error.StorageFailure
import com.wire.kalium.logic.data.asset.AttachmentType
import com.wire.kalium.logic.data.message.SelfDeletionTimer
import com.wire.kalium.logic.feature.client.IsWireCellsEnabledUseCase
import com.wire.kalium.logic.feature.conversation.ObserveConversationDetailsUseCase
import com.wire.kalium.logic.feature.selfDeletingMessages.ObserveSelfDeletionTimerSettingsForConversationUseCase
import com.wire.kalium.logic.feature.selfDeletingMessages.PersistNewSelfDeletionTimerUseCase
import com.wire.kalium.logic.feature.user.ObserveSelfUserUseCase
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(CoroutineTestExtension::class, SnapshotExtension::class)
class ImportMediaAuthenticatedViewModelTest {
    private val dispatcherProvider = TestDispatcherProvider()

    @Test
    fun `given search query, when collecting conversations, then call use case with proper params`() = runTest(dispatcherProvider.main()) {
        // Given
        val searchQueryText = "search"
        val (arrangement, viewModel) = Arrangement().arrange()
        viewModel.importMediaState.conversations.test {
            // When
            viewModel.searchQueryTextState.setTextAndPlaceCursorAtEnd(searchQueryText)
            advanceUntilIdle()
            // Then
            coVerify(exactly = 1) {
                arrangement.getConversationsPaginated(
                    searchQuery = searchQueryText,
                    fromArchive = false,
                    newActivitiesOnTop = false,
                    onlyInteractionEnabled = true,
                    useStrictMlsFilter = false,
                )
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `given drive permissions enabled, when clicking a viewer only conversation, then do not select it`() =
        runTest(dispatcherProvider.main()) {
            // Given
            val (arrangement, viewModel) = Arrangement(drivePermissionsEnabled = true).arrange()

            // When
            viewModel.onConversationClicked(TestConversationItem.VIEWER_ONLY_GROUP)
            advanceUntilIdle()

            // Then
            assertTrue(viewModel.importMediaState.selectedConversationItem.isEmpty())
            coVerify(exactly = 0) {
                arrangement.observeSelfDeletionSettingsForConversation(any(), any())
            }
        }

    @Test
    fun `given drive permissions enabled, when clicking a conversation with edit access, then select it`() =
        runTest(dispatcherProvider.main()) {
            // Given
            val (_, viewModel) = Arrangement(drivePermissionsEnabled = true).arrange()

            // When
            viewModel.onConversationClicked(TestConversationItem.GROUP)
            advanceUntilIdle()

            // Then
            assertEquals(
                listOf(TestConversationItem.GROUP.conversationId),
                viewModel.importMediaState.selectedConversationItem
            )
        }

    @Test
    fun `given drive permissions disabled, when clicking a viewer only conversation, then select it`() =
        runTest(dispatcherProvider.main()) {
            // Given
            val (_, viewModel) = Arrangement(drivePermissionsEnabled = false).arrange()

            // When
            viewModel.onConversationClicked(TestConversationItem.VIEWER_ONLY_GROUP)
            advanceUntilIdle()

            // Then
            assertEquals(
                listOf(TestConversationItem.VIEWER_ONLY_GROUP.conversationId),
                viewModel.importMediaState.selectedConversationItem
            )
        }

    @Test
    fun `given team drive is offboarded, when clicking a drive conversation, then do not select it`() =
        runTest(dispatcherProvider.main()) {
            val (_, viewModel) = Arrangement(driveOffboarded = true).arrange()

            viewModel.onConversationClicked(TestConversationItem.GROUP.copy(isDriveConversation = true))
            advanceUntilIdle()

            assertTrue(viewModel.importMediaState.selectedConversationItem.isEmpty())
        }

    @Test
    fun `given team drive is offboarded, when clicking a regular group, then select it`() =
        runTest(dispatcherProvider.main()) {
            val (_, viewModel) = Arrangement(driveOffboarded = true).arrange()

            viewModel.onConversationClicked(TestConversationItem.GROUP)
            advanceUntilIdle()

            assertEquals(listOf(TestConversationItem.GROUP.conversationId), viewModel.importMediaState.selectedConversationItem)
        }

    @Test
    fun `given a selected conversation, when it is deleted, then clear the selection and timer`() =
        runTest(dispatcherProvider.main()) {
            val conversation = TestConversationItem.GROUP
            val details = MutableStateFlow<ObserveConversationDetailsUseCase.Result>(
                ObserveConversationDetailsUseCase.Result.Success(mockk())
            )
            val arrangement = Arrangement()
            val timer = SelfDeletionTimer.Enabled(1.minutes)
            coEvery {
                arrangement.observeSelfDeletionSettingsForConversation(conversation.conversationId, true)
            } returns flowOf(timer)
            coEvery { arrangement.observeConversationDetails(conversation.conversationId) } returns details
            val (_, viewModel) = arrangement.arrange()

            viewModel.onConversationClicked(conversation)
            advanceUntilIdle()
            assertEquals(listOf(conversation.conversationId), viewModel.importMediaState.selectedConversationItem)
            assertEquals(timer, viewModel.importMediaState.selfDeletingTimer)

            details.value = ObserveConversationDetailsUseCase.Result.Failure(StorageFailure.DataNotFound)
            advanceUntilIdle()

            assertTrue(viewModel.importMediaState.selectedConversationItem.isEmpty())
            assertEquals(SelfDeletionTimer.Disabled, viewModel.importMediaState.selfDeletingTimer)
        }

    @Test
    fun `given deletion has not reached the selection observer, when checking before send, then reject the conversation`() =
        runTest(dispatcherProvider.main()) {
            val conversation = TestConversationItem.GROUP
            val arrangement = Arrangement()
            coEvery { arrangement.observeConversationDetails(conversation.conversationId) } returnsMany listOf(
                flowOf(ObserveConversationDetailsUseCase.Result.Success(mockk())),
                flowOf(ObserveConversationDetailsUseCase.Result.Failure(StorageFailure.DataNotFound))
            )
            val (_, viewModel) = arrangement.arrange()

            viewModel.onConversationClicked(conversation)
            advanceUntilIdle()
            assertEquals(listOf(conversation.conversationId), viewModel.importMediaState.selectedConversationItem)

            assertFalse(viewModel.isSelectedConversationAvailable(conversation.conversationId))
            assertTrue(viewModel.importMediaState.selectedConversationItem.isEmpty())
        }

    @Test
    fun `given a different conversation is selected, when the previous one is deleted, then keep the new selection`() =
        runTest(dispatcherProvider.main()) {
            val previousConversation = TestConversationItem.GROUP
            val currentConversation = TestConversationItem.PRIVATE.copy(
                conversationId = previousConversation.conversationId.copy(value = "current")
            )
            val details = MutableStateFlow<ObserveConversationDetailsUseCase.Result>(
                ObserveConversationDetailsUseCase.Result.Success(mockk())
            )
            val arrangement = Arrangement()
            coEvery { arrangement.observeConversationDetails(previousConversation.conversationId) } returns details
            val (_, viewModel) = arrangement.arrange()

            viewModel.onConversationClicked(previousConversation)
            advanceUntilIdle()
            viewModel.onConversationClicked(currentConversation)
            advanceUntilIdle()

            details.value = ObserveConversationDetailsUseCase.Result.Failure(StorageFailure.DataNotFound)
            advanceUntilIdle()

            assertEquals(listOf(currentConversation.conversationId), viewModel.importMediaState.selectedConversationItem)
            assertTrue(viewModel.isSelectedConversationAvailable(currentConversation.conversationId))
        }

    @Test
    fun `given content uri from Wire file provider, when checking provider uri, then match it`() {
        val uri = testUri(authority = "com.wire.android.provider")

        assertTrue(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given uppercase content scheme from Wire file provider, when checking provider uri, then match it`() {
        val uri = testUri(scheme = "CONTENT", authority = "com.wire.android.provider")

        assertTrue(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given user-qualified content uri from Wire file provider, when checking provider uri, then match it`() {
        val uri = testUri(authority = "10@com.wire.android.provider")

        assertTrue(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given file uri with Wire authority, when checking provider uri, then reject it`() {
        val uri = testUri(scheme = "file", authority = "com.wire.android.provider")

        assertFalse(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given uri from provider with Wire authority prefix, when checking provider uri, then reject it`() {
        val uri = testUri(authority = "com.wire.android.provider.evil")

        assertFalse(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given uri from another content provider, when checking provider uri, then reject it`() {
        val uri = testUri(authority = "com.android.providers.media.documents")

        assertFalse(uri.isWireFileProviderUri("com.wire.android.provider"))
    }

    @Test
    fun `given Wire provider uri from trusted Wire caller, when checking public share rejection, then allow it`() {
        val uri = testUri(authority = "com.wire.android.provider")

        assertFalse(
            uri.shouldRejectWireFileProviderShare(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = true
            )
        )
    }

    @Test
    fun `given Wire provider uri without trusted Wire caller, when checking public share rejection, then reject it`() {
        val uri = testUri(authority = "com.wire.android.provider")

        assertTrue(
            uri.shouldRejectWireFileProviderShare(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = false
            )
        )
    }

    @Test
    fun `given external provider uri without trusted Wire caller, when checking public share rejection, then allow it`() {
        val uri = testUri(authority = "com.android.providers.media.documents")

        assertFalse(
            uri.shouldRejectWireFileProviderShare(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = false
            )
        )
    }

    @Test
    fun `given readable work-profile Wire uri, when checking caller access, then preserve and check original uri`() {
        val workProfileUri = testUri(authority = "10@com.wire.android.provider")
        var checkedUri: Uri? = null

        val result = listOf(workProfileUri).areWireFileProviderUrisReadableBy("com.wire.android.provider") { uri ->
            checkedUri = uri
            true
        }

        assertTrue(result)
        assertSame(workProfileUri, checkedUri)
    }

    @Test
    fun `given one unreadable Wire uri, when checking caller access, then reject all Wire uris`() {
        val readableUri = testUri(authority = "10@com.wire.android.provider")
        val unreadableUri = testUri(authority = "0@com.wire.android.provider")

        val result = listOf(readableUri, unreadableUri)
            .areWireFileProviderUrisReadableBy("com.wire.android.provider") { uri ->
                uri === readableUri
            }

        assertFalse(result)
    }

    @Test
    fun `given caller permission check fails, when checking caller access, then reject Wire uris`() {
        val wireUri = testUri(authority = "10@com.wire.android.provider")

        val result = listOf(wireUri).areWireFileProviderUrisReadableBy("com.wire.android.provider") {
            throw SecurityException("Caller access is unavailable")
        }

        assertFalse(result)
    }

    @Test
    fun `given only external provider uris, when checking Wire caller access, then do not invoke permission check`() {
        val externalUri = testUri(authority = "com.android.providers.media.documents")
        var permissionChecked = false

        val result = listOf(externalUri).areWireFileProviderUrisReadableBy("com.wire.android.provider") {
            permissionChecked = true
            true
        }

        assertFalse(result)
        assertFalse(permissionChecked)
    }

    @Test
    fun `given untrusted public share with Wire provider uri, when handling sharing uris, then reject whole intent`() =
        runTest(dispatcherProvider.main()) {
            val wireUri = testUri(authority = "com.wire.android.provider")
            val externalUri = testUri(authority = "com.android.providers.media.documents")
            val (arrangement, viewModel) = Arrangement()
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(assetBundle("external-file.zip")))
                .arrange()

            viewModel.handleReceivedUrisFromSharingIntent(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = false,
                uris = listOf(wireUri, externalUri)
            )

            assertTrue(viewModel.importMediaState.importedAssets.isEmpty())
            coVerify(exactly = 0) {
                arrangement.handleUriAssetUseCase.invoke(any(), any())
            }
        }

    @Test
    fun `given readable work-profile Wire uri, when handling sharing uris, then import original uri`() =
        runTest(dispatcherProvider.main()) {
            val wireUri = testUri(authority = "10@com.wire.android.provider")
            val assetBundle = assetBundle("wire-file.zip")
            val (arrangement, viewModel) = Arrangement()
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(assetBundle))
                .arrange()

            viewModel.handleReceivedUrisFromSharingIntent(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = true,
                uris = listOf(wireUri)
            )

            assertEquals(assetBundle, viewModel.importMediaState.importedAssets.single().assetBundle)
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(wireUri, saveToDeviceIfInvalid = false)
            }
        }

    @Test
    fun `given trusted public share with mixed Wire and external provider uris, when handling sharing uris, then import all`() =
        runTest(dispatcherProvider.main()) {
            val wireUri = testUri(authority = "com.wire.android.provider")
            val externalUri = testUri(authority = "com.android.providers.media.documents")
            val wireAssetBundle = assetBundle("wire-file.zip")
            val externalAssetBundle = assetBundle("external-file.zip")
            val (arrangement, viewModel) = Arrangement()
                .withHandleUriAsset(wireUri, HandleUriAssetUseCase.Result.Success(wireAssetBundle))
                .withHandleUriAsset(externalUri, HandleUriAssetUseCase.Result.Success(externalAssetBundle))
                .arrange()

            viewModel.handleReceivedUrisFromSharingIntent(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = true,
                uris = listOf(wireUri, externalUri)
            )

            assertEquals(
                listOf(wireAssetBundle, externalAssetBundle),
                viewModel.importMediaState.importedAssets.map { it.assetBundle }
            )
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(wireUri, saveToDeviceIfInvalid = false)
            }
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(externalUri, saveToDeviceIfInvalid = false)
            }
        }

    @Test
    fun `given untrusted public share with only external provider uris, when handling sharing uris, then import all`() =
        runTest(dispatcherProvider.main()) {
            val firstExternalUri = testUri(authority = "com.android.providers.media.documents")
            val secondExternalUri = testUri(authority = "com.google.android.apps.photos.contentprovider")
            val firstAssetBundle = assetBundle("first-external-file.zip")
            val secondAssetBundle = assetBundle("second-external-file.zip")
            val (arrangement, viewModel) = Arrangement()
                .withHandleUriAsset(firstExternalUri, HandleUriAssetUseCase.Result.Success(firstAssetBundle))
                .withHandleUriAsset(secondExternalUri, HandleUriAssetUseCase.Result.Success(secondAssetBundle))
                .arrange()

            viewModel.handleReceivedUrisFromSharingIntent(
                providerAuthority = "com.wire.android.provider",
                hasTrustedWireCaller = false,
                uris = listOf(firstExternalUri, secondExternalUri)
            )

            assertEquals(
                listOf(firstAssetBundle, secondAssetBundle),
                viewModel.importMediaState.importedAssets.map { it.assetBundle }
            )
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(firstExternalUri, saveToDeviceIfInvalid = false)
            }
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(secondExternalUri, saveToDeviceIfInvalid = false)
            }
        }

    @Test
    fun `given Wire provider uri under shared files, when checking internal share uri, then allow it`() {
        val uri = testUri(pathSegments = listOf("shared_files", "wire-logs.zip"))

        assertTrue(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given user-qualified Wire provider uri, when checking internal share uri, then reject it`() {
        val uri = testUri(
            authority = "10@com.wire.android.provider",
            pathSegments = listOf("shared_files", "wire-logs.zip")
        )

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given uri from another provider under shared files, when checking internal share uri, then reject it`() {
        val uri = testUri(
            authority = "com.android.providers.media.documents",
            pathSegments = listOf("shared_files", "wire-logs.zip")
        )

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given Wire provider uri outside shared files, when checking internal share uri, then reject it`() {
        val uri = testUri(pathSegments = listOf("cached_files", "private-file.zip"))

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given Wire provider uri with shared files prefix confusion, when checking internal share uri, then reject it`() {
        val uri = testUri(pathSegments = listOf("shared_files_evil", "private-file.zip"))

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given Wire provider uri with only shared files root, when checking internal share uri, then reject it`() {
        val uri = testUri(pathSegments = listOf("shared_files"))

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given Wire provider uri with traversal segment, when checking internal share uri, then reject it`() {
        val uri = testUri(pathSegments = listOf("shared_files", "..", "cached_files", "private-file.zip"))

        assertFalse(uri.isWireInternalShareUri("com.wire.android.provider"))
    }

    @Test
    fun `given internal Wire file provider uri, when handling internal share, then import it`() = runTest(dispatcherProvider.main()) {
        val uri = testUri(pathSegments = listOf("shared_files", "wire-logs.zip"))
        val assetBundle = AssetBundle(
            key = "key",
            mimeType = "application/zip",
            dataPath = "/tmp/wire-logs.zip".toPath(),
            dataSize = 100L,
            fileName = "wire-logs.zip",
            assetType = AttachmentType.GENERIC_FILE
        )
        val (arrangement, viewModel) = Arrangement()
            .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(assetBundle))
            .arrange()

        viewModel.handleReceivedDataFromInternalShare(listOf(uri))

        assertEquals(assetBundle, viewModel.importMediaState.importedAssets.single().assetBundle)
        coVerify(exactly = 1) {
            arrangement.handleUriAssetUseCase.invoke(uri, saveToDeviceIfInvalid = false)
        }
    }

    @Test
    fun `given mixed internal share uris, when handling internal share, then import only allowed Wire shared files`() =
        runTest(dispatcherProvider.main()) {
            val validUri = testUri(pathSegments = listOf("shared_files", "wire-logs.zip"))
            val wrongRootUri = testUri(pathSegments = listOf("cached_files", "private-file.zip"))
            val wrongProviderUri = testUri(
                authority = "com.android.providers.media.documents",
                pathSegments = listOf("shared_files", "wire-logs.zip")
            )
            val assetBundle = assetBundle(fileName = "wire-logs.zip")
            val (arrangement, viewModel) = Arrangement()
                .withHandleUriAsset(HandleUriAssetUseCase.Result.Success(assetBundle))
                .arrange()

            viewModel.handleReceivedDataFromInternalShare(listOf(validUri, wrongRootUri, wrongProviderUri))

            assertEquals(listOf(assetBundle), viewModel.importMediaState.importedAssets.map { it.assetBundle })
            coVerify(exactly = 1) {
                arrangement.handleUriAssetUseCase.invoke(validUri, saveToDeviceIfInvalid = false)
            }
            coVerify(exactly = 0) {
                arrangement.handleUriAssetUseCase.invoke(wrongRootUri, any())
            }
            coVerify(exactly = 0) {
                arrangement.handleUriAssetUseCase.invoke(wrongProviderUri, any())
            }
        }

    @Test
    fun `given internal Wire provider uri outside shared files, when handling internal share, then reject it`() =
        runTest(dispatcherProvider.main()) {
            val uri = testUri(pathSegments = listOf("cached_files", "private-file.zip"))
            val (arrangement, viewModel) = Arrangement().arrange()

            viewModel.handleReceivedDataFromInternalShare(listOf(uri))

            assertTrue(viewModel.importMediaState.importedAssets.isEmpty())
            coVerify(exactly = 0) {
                arrangement.handleUriAssetUseCase.invoke(any(), any())
            }
        }

    @Test
    fun `given internal uri from another provider, when handling internal share, then reject it`() =
        runTest(dispatcherProvider.main()) {
            val uri = testUri(
                authority = "com.android.providers.media.documents",
                pathSegments = listOf("shared_files", "wire-logs.zip")
            )
            val (arrangement, viewModel) = Arrangement().arrange()

            viewModel.handleReceivedDataFromInternalShare(listOf(uri))

            assertTrue(viewModel.importMediaState.importedAssets.isEmpty())
            coVerify(exactly = 0) {
                arrangement.handleUriAssetUseCase.invoke(any(), any())
            }
        }

    private fun testUri(
        scheme: String = "content",
        authority: String = "com.wire.android.provider",
        pathSegments: List<String> = emptyList()
    ): Uri = mockk {
        every { this@mockk.scheme } returns scheme
        every { this@mockk.authority } returns authority
        every { this@mockk.pathSegments } returns pathSegments
    }

    private fun assetBundle(fileName: String) = AssetBundle(
        key = "key",
        mimeType = "application/zip",
        dataPath = "/tmp/$fileName".toPath(),
        dataSize = 100L,
        fileName = fileName,
        assetType = AttachmentType.GENERIC_FILE
    )

    inner class Arrangement(
        private val drivePermissionsEnabled: Boolean = false,
        private val driveOffboarded: Boolean = false,
    ) {
        val context = mockk<Context> {
            every { packageName } returns "com.wire.android"
        }

        @MockK
        lateinit var getSelfUser: ObserveSelfUserUseCase

        @MockK
        lateinit var getConversationsPaginated: GetConversationsFromSearchUseCase

        @MockK
        lateinit var observeConversationDetails: ObserveConversationDetailsUseCase

        @MockK
        lateinit var handleUriAssetUseCase: HandleUriAssetUseCase

        @MockK
        lateinit var isWireCellsEnabled: IsWireCellsEnabledUseCase

        @MockK
        lateinit var persistNewSelfDeletionTimerUseCase: PersistNewSelfDeletionTimerUseCase

        @MockK
        lateinit var observeSelfDeletionSettingsForConversation: ObserveSelfDeletionTimerSettingsForConversationUseCase

        init {
            MockKAnnotations.init(this, relaxUnitFun = true)
            coEvery {
                getConversationsPaginated.invoke(any(), any(), any(), any(), useStrictMlsFilter = any())
            } returns flowOf(
                PagingData.from(listOf(TestConversationItem.CONNECTION, TestConversationItem.PRIVATE, TestConversationItem.GROUP))
            )
            coEvery {
                getSelfUser.invoke()
            } returns flowOf(TestUser.SELF_USER)
            coEvery { observeConversationDetails(any()) } returns flowOf(ObserveConversationDetailsUseCase.Result.Success(mockk()))
            coEvery {
                observeSelfDeletionSettingsForConversation(any(), any())
            } returns flowOf(SelfDeletionTimer.Disabled)
            coEvery { isWireCellsEnabled() } returns !driveOffboarded
            mockUri()
        }

        fun withHandleUriAsset(result: HandleUriAssetUseCase.Result) = apply {
            coEvery { handleUriAssetUseCase.invoke(any(), any()) } returns result
        }

        fun withHandleUriAsset(uri: Uri, result: HandleUriAssetUseCase.Result) = apply {
            coEvery { handleUriAssetUseCase.invoke(uri, any()) } returns result
        }

        fun arrange() = this to ImportMediaAuthenticatedViewModel(
            context = context,
            getSelf = getSelfUser,
            getConversationsPaginated = getConversationsPaginated,
            observeConversationDetails = observeConversationDetails,
            handleUriAsset = handleUriAssetUseCase,
            persistNewSelfDeletionTimerUseCase = persistNewSelfDeletionTimerUseCase,
            observeSelfDeletionSettingsForConversation = observeSelfDeletionSettingsForConversation,
            dispatchers = dispatcherProvider,
            drivePermissionsEnabled = drivePermissionsEnabled,
            isWireCellsEnabled = isWireCellsEnabled,
            driveOffboardingEnabled = true,
        )
    }
}
