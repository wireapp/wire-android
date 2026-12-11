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
package com.wire.android.ui.settings.devices

import app.cash.turbine.test
import com.wire.android.assertIs
import com.wire.android.config.CoroutineTestExtension
import com.wire.android.framework.TestClient
import com.wire.android.framework.TestUser
import com.wire.android.ui.authentication.devices.remove.RemoveDeviceDialogState
import com.wire.android.ui.authentication.devices.remove.RemoveDeviceError
import com.wire.android.ui.settings.devices.DeviceDetailsViewModelTest.Arrangement.Companion.CLIENT_ID
import com.wire.android.ui.settings.devices.DeviceDetailsViewModelTest.Arrangement.Companion.MLS_CLIENT_IDENTITY_WITH_VALID_E2EI
import com.wire.android.util.ui.UIText
import com.wire.kalium.common.error.CoreFailure
import com.wire.kalium.common.error.NetworkFailure
import com.wire.kalium.common.error.StorageFailure
import com.wire.kalium.logic.data.client.ClientType
import com.wire.kalium.logic.data.conversation.ClientId
import com.wire.kalium.logic.data.id.QualifiedClientID
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.client.ClientFingerprintUseCase
import com.wire.kalium.logic.feature.client.DeleteClientResult
import com.wire.kalium.logic.feature.client.DeleteClientUseCase
import com.wire.kalium.logic.feature.client.GetClientDetailsResult
import com.wire.kalium.logic.feature.client.ObserveClientDetailsUseCase
import com.wire.kalium.logic.feature.client.Result
import com.wire.kalium.logic.feature.client.UpdateClientVerificationStatusUseCase
import com.wire.kalium.logic.feature.debug.BreakSessionResult
import com.wire.kalium.logic.feature.debug.BreakSessionUseCase
import com.wire.kalium.logic.feature.e2ei.Handle
import com.wire.kalium.logic.feature.e2ei.MLSClientE2EIStatus
import com.wire.kalium.logic.feature.e2ei.MLSClientIdentity
import com.wire.kalium.logic.feature.e2ei.MLSCredentialsType
import com.wire.kalium.logic.feature.e2ei.X509Identity
import com.wire.kalium.logic.feature.e2ei.usecase.GetMLSClientIdentityResult
import com.wire.kalium.logic.feature.e2ei.usecase.GetMLSClientIdentityUseCase
import com.wire.kalium.logic.feature.user.GetUserInfoResult
import com.wire.kalium.logic.feature.user.IsE2EIEnabledUseCase
import com.wire.kalium.logic.feature.user.IsPasswordRequiredUseCase
import com.wire.kalium.logic.feature.user.ObserveUserInfoUseCase
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.time.Instant
import okio.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(CoroutineTestExtension::class)
class DeviceDetailsViewModelTest {

    @Test
    fun `given a self client id, when fetching details, then returns device information`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
            .arrange()

        // then
        assertEquals(CLIENT_ID, viewModel.state.device.clientId)
    }

    @Test
    fun `given a self client id, when fetching details fails, then returns InitError`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(
                GetClientDetailsResult.Failure.Generic(CoreFailure.Unknown(RuntimeException("error")))
            )
            .arrange()

        // then
        assertIs<RemoveDeviceError.InitError>(viewModel.state.error)
    }

    @Test
    fun `given a self client id, when removing a device and password not required, then should delete the device`() = runTest {
        // given
        val (arrangement, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
            .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(false))
            .withDeleteDeviceResult(DeleteClientResult.Success)
            .arrange()

        viewModel.removeDevice()

        // then
        coVerify {
            arrangement.deleteClientUseCase(any())
        }
        assertEquals(true, viewModel.state.deviceRemoved)
    }

    @Test
    fun `given a self client id, when removing a device and password required, then should emit to show password dialog`() = runTest {
        val (arrangement, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
            .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(true))
            .arrange()

        viewModel.removeDevice()

        coVerify(exactly = 0) {
            arrangement.deleteClientUseCase(any())
        }
        assertEquals(false, viewModel.state.deviceRemoved)
        assertIs<RemoveDeviceDialogState.Visible>(viewModel.state.removeDeviceDialogState)
        assertIs<RemoveDeviceError.None>(viewModel.state.error)
    }

    @Test
    fun `given a dismiss dialog clicked, when password required dialog is visible, then should emit to hide password dialog`() =
        runTest {
            val (arrangement, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
                .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(true))
                .arrange()

            viewModel.onDialogDismissed()

            coVerify(exactly = 0) {
                arrangement.deleteClientUseCase(any())
            }
            assertEquals(false, viewModel.state.deviceRemoved)
            assertIs<RemoveDeviceDialogState.Hidden>(viewModel.state.removeDeviceDialogState)
            assertIs<RemoveDeviceError.None>(viewModel.state.error)
        }

    @Test
    fun `given an error on password dialog, when error should be cleared, then should emit to clear the error`() =
        runTest {
            val (arrangement, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
                .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(true))
                .withDeleteDeviceResult(DeleteClientResult.Failure.Generic(CoreFailure.Unknown(RuntimeException("error"))))
                .arrange()

            viewModel.removeDevice()
            viewModel.clearDeleteClientError()

            coVerify(exactly = 0) {
                arrangement.deleteClientUseCase.invoke(any())
            }
            assertEquals(false, viewModel.state.deviceRemoved)
            assertIs<RemoveDeviceDialogState.Visible>(viewModel.state.removeDeviceDialogState)
            assertIs<RemoveDeviceError.None>(viewModel.state.error)
        }

    @Test
    fun `given a password dialog, when confirmation clicked, then should call to delete device`() =
        runTest {
            val (arrangement, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
                .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(true))
                .withDeleteDeviceResult(DeleteClientResult.Success)
                .arrange()

            viewModel.removeDevice()
            viewModel.onRemoveConfirmed()
            advanceUntilIdle()

            coVerify {
                arrangement.deleteClientUseCase.invoke(any())
            }
            assertEquals(true, viewModel.state.deviceRemoved)
            assertIs<RemoveDeviceDialogState.Visible>(viewModel.state.removeDeviceDialogState).let {
                assertEquals(true, it.removeEnabled == false)
            }
            assertIs<RemoveDeviceError.None>(viewModel.state.error)
        }

    @Test
    fun `given remove a device succeeds, then should call deletion of device`() =
        runTest {
            val (arrangement, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, false))
                .withUserRequiresPasswordResult(IsPasswordRequiredUseCase.Result.Success(false))
                .withDeleteDeviceResult(DeleteClientResult.Success)
                .arrange()

            viewModel.removeDevice()

            coVerify {
                arrangement.deleteClientUseCase(any())
            }
            assertEquals(true, viewModel.state.deviceRemoved)
            assertIs<RemoveDeviceDialogState.Hidden>(viewModel.state.removeDeviceDialogState)
            assertIs<RemoveDeviceError.None>(viewModel.state.error)
        }

    @Test
    fun `given self legal hold client, when fetching state, then canBeRemoved is false`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.LegalHold), false))
            .arrange()
        // then
        assertEquals(false, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given self temporary client, when fetching state, then canBeRemoved is true`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.Temporary), false))
            .arrange()
        // then
        assertEquals(true, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given self permanent client, when fetching state, then canBeRemoved is true`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.Permanent), false))
            .arrange()
        // then
        assertEquals(true, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given self permanent current client, when fetching state, then canBeRemoved is false`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.Permanent), true))
            .arrange()
        // then
        assertEquals(false, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given self client with null type, when fetching state, then canBeRemoved is true`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup()
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = null), false))
            .arrange()
        // then
        assertEquals(true, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given other user temporary client, when fetching state, then canBeRemoved is false`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup(userId = UserId("otherUserId", "otherUserDomain"))
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.Temporary), false))
            .arrange()
        // then
        assertEquals(false, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given other user permanent client, when fetching state, then canBeRemoved is false`() = runTest {
        // given
        val (_, viewModel) = Arrangement()
            .withRequiredMockSetup(userId = UserId("otherUserId", "otherUserDomain"))
            .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT.copy(type = ClientType.Permanent), false))
            .arrange()
        // then
        assertEquals(false, viewModel.state.canBeRemoved)
    }

    @Test
    fun `given get certificate clicked, then should call GetE2EICertificate`() =
        runTest {
            val (arrangement, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, true))
                .arrange()

            viewModel.enrollE2EICertificate()

            assertEquals(true, viewModel.state.isLoadingCertificate)
            assertEquals(true, viewModel.state.startGettingE2EICertificate)
        }

    @Test
    fun `given a client with E2EI certificate, when fetching details, then returns device information`() {
        runTest {
            // given
            val (_, viewModel) = Arrangement()
                .withRequiredMockSetup()
                .withClientDetailsResult(GetClientDetailsResult.Success(TestClient.CLIENT, true))
                .withE2eiCertificate(GetMLSClientIdentityResult.Success(MLS_CLIENT_IDENTITY_WITH_VALID_E2EI))
                .arrange()

            // then
            assertEquals(MLS_CLIENT_IDENTITY_WITH_VALID_E2EI, viewModel.state.device.mlsClientIdentity)
        }
    }

    @Test
    fun `given a device with an MLS identity, when Proteus verification changes, then the MLS identity is retained`() = runTest {
        val client = TestClient.CLIENT.copy(isVerified = false)
        val identity = Arrangement.MLS_CLIENT_IDENTITY_WITHOUT_E2EI
        val clientDetails = MutableStateFlow(GetClientDetailsResult.Success(client, isCurrentClient = false))
        val (_, viewModel) = Arrangement()
            .withClientDetailsFlow(clientDetails)
            .withE2eiCertificate(GetMLSClientIdentityResult.Success(identity))
            .arrange()
        advanceUntilIdle()

        assertEquals(false, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)

        clientDetails.value = GetClientDetailsResult.Success(client.copy(isVerified = true), isCurrentClient = false)
        advanceUntilIdle()

        assertEquals(true, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)

        clientDetails.value = GetClientDetailsResult.Success(client, isCurrentClient = false)
        advanceUntilIdle()

        assertEquals(false, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)
    }

    @Test
    fun `verification switch updates immediately in both directions and keeps the MLS identity`() = runTest {
        val client = TestClient.CLIENT.copy(isVerified = false)
        val identity = Arrangement.MLS_CLIENT_IDENTITY_WITHOUT_E2EI
        val clientDetails = MutableStateFlow(GetClientDetailsResult.Success(client, isCurrentClient = false))
        val verifySave = CompletableDeferred<UpdateClientVerificationStatusUseCase.Result>()
        val unverifySave = CompletableDeferred<UpdateClientVerificationStatusUseCase.Result>()
        val (arrangement, viewModel) = Arrangement()
            .withClientDetailsFlow(clientDetails)
            .withE2eiCertificate(GetMLSClientIdentityResult.Success(identity))
            .arrange()
        coEvery { arrangement.updateClientVerificationStatus(any(), CLIENT_ID, true) } coAnswers { verifySave.await() }
        coEvery { arrangement.updateClientVerificationStatus(any(), CLIENT_ID, false) } coAnswers { unverifySave.await() }

        viewModel.onUpdateVerificationStatus(true)

        assertEquals(true, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)

        val refreshedClient = client.copy(model = "Refreshed device")
        clientDetails.value = GetClientDetailsResult.Success(refreshedClient, isCurrentClient = false)
        advanceUntilIdle()
        assertEquals(UIText.DynamicString("Refreshed device"), viewModel.state.device.name)
        assertEquals(true, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)

        viewModel.onUpdateVerificationStatus(false)
        coVerify(exactly = 0) { arrangement.updateClientVerificationStatus(any(), CLIENT_ID, false) }
        verifySave.complete(UpdateClientVerificationStatusUseCase.Result.Success)
        advanceUntilIdle()
        assertEquals(true, viewModel.state.device.isVerifiedProteus)

        clientDetails.value = GetClientDetailsResult.Success(refreshedClient.copy(isVerified = true), isCurrentClient = false)
        advanceUntilIdle()
        assertEquals(true, viewModel.state.device.isVerifiedProteus)

        viewModel.onUpdateVerificationStatus(false)

        assertEquals(false, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)

        clientDetails.value = GetClientDetailsResult.Success(client, isCurrentClient = false)
        advanceUntilIdle()
        unverifySave.complete(UpdateClientVerificationStatusUseCase.Result.Success)
        advanceUntilIdle()

        assertEquals(false, viewModel.state.device.isVerifiedProteus)
        assertEquals(identity, viewModel.state.device.mlsClientIdentity)
    }

    @Test
    fun `failed verification save restores the last observed status and can be retried`() = runTest {
        val client = TestClient.CLIENT.copy(isVerified = true)
        val clientDetails = MutableStateFlow(GetClientDetailsResult.Success(client, isCurrentClient = false))
        val identity = Arrangement.MLS_CLIENT_IDENTITY_WITHOUT_E2EI
        val save = CompletableDeferred<UpdateClientVerificationStatusUseCase.Result>()
        val (arrangement, viewModel) = Arrangement()
            .withClientDetailsFlow(clientDetails)
            .withE2eiCertificate(GetMLSClientIdentityResult.Success(identity))
            .arrange()
        coEvery { arrangement.updateClientVerificationStatus(any(), CLIENT_ID, false) } coAnswers { save.await() }

        viewModel.actions.test {
            viewModel.onUpdateVerificationStatus(false)
            assertEquals(false, viewModel.state.device.isVerifiedProteus)
            clientDetails.value = GetClientDetailsResult.Success(client.copy(model = "Refreshed device"), isCurrentClient = false)
            advanceUntilIdle()

            save.complete(UpdateClientVerificationStatusUseCase.Result.Failure(StorageFailure.DataNotFound))
            assertEquals(DeviceDetailsAction.ShowVerificationError, awaitItem())
            assertEquals(true, viewModel.state.device.isVerifiedProteus)
            assertEquals(identity, viewModel.state.device.mlsClientIdentity)
            assertEquals(UIText.DynamicString("Refreshed device"), viewModel.state.device.name)
            expectNoEvents()

            viewModel.onUpdateVerificationStatus(false)
            assertEquals(DeviceDetailsAction.ShowVerificationError, awaitItem())
            assertEquals(true, viewModel.state.device.isVerifiedProteus)
            expectNoEvents()
        }
        coVerify(exactly = 2) { arrangement.updateClientVerificationStatus(any(), CLIENT_ID, false) }
    }

    private class Arrangement {

        @MockK
        lateinit var deleteClientUseCase: DeleteClientUseCase

        @MockK
        lateinit var observeClientDetails: ObserveClientDetailsUseCase

        @MockK
        lateinit var deviceFingerprint: ClientFingerprintUseCase

        @MockK
        lateinit var updateClientVerificationStatus: UpdateClientVerificationStatusUseCase

        @MockK
        lateinit var isPasswordRequiredUseCase: IsPasswordRequiredUseCase

        @MockK
        lateinit var observeUserInfo: ObserveUserInfoUseCase

        @MockK
        lateinit var getE2eiCertificate: GetMLSClientIdentityUseCase

        @MockK
        lateinit var isE2EIEnabledUseCase: IsE2EIEnabledUseCase

        @MockK
        lateinit var breakSession: BreakSessionUseCase

        val currentUserId = UserId("currentUserId", "currentUserDomain")
        private var navigationArgs = DeviceDetailsViewModelArgs(currentUserId, CLIENT_ID)

        val viewModel by lazy {
            DeviceDetailsViewModel(
                navigationArgs = navigationArgs,
                deleteClient = deleteClientUseCase,
                observeClientDetails = observeClientDetails,
                isPasswordRequired = isPasswordRequiredUseCase,
                fingerprintUseCase = deviceFingerprint,
                updateClientVerificationStatus = updateClientVerificationStatus,
                currentUserId = currentUserId,
                observeUserInfo = observeUserInfo,
                mlsClientIdentity = getE2eiCertificate,
                isE2EIEnabledUseCase = isE2EIEnabledUseCase,
                breakSession = breakSession
            )
        }

        init {
            MockKAnnotations.init(this, relaxUnitFun = true)
            withFingerprintSuccess()
            coEvery { observeUserInfo(any()) } returns flowOf(GetUserInfoResult.Success(TestUser.OTHER_USER, null))
            coEvery { getE2eiCertificate(any()) } returns GetMLSClientIdentityResult.Success(MLS_CLIENT_IDENTITY_WITHOUT_E2EI)
            coEvery { isE2EIEnabledUseCase() } returns true
            coEvery { breakSession(any(), any()) } returns BreakSessionResult.Success
        }

        fun withUserRequiresPasswordResult(result: IsPasswordRequiredUseCase.Result = IsPasswordRequiredUseCase.Result.Success(true)) =
            apply {
                coEvery { isPasswordRequiredUseCase() } returns result
            }

        fun withFingerprintSuccess() = apply {
            coEvery { deviceFingerprint(any(), any()) } returns Result.Success("fingerprint")
        }

        fun withFingerprintFailure() = apply {
            coEvery { deviceFingerprint(any(), any()) } returns Result.Failure(
                NetworkFailure.NoNetworkConnection(
                    IOException()
                )
            )
        }

        fun withClientDetailsResult(result: GetClientDetailsResult) = withClientDetailsFlow(flowOf(result))

        fun withClientDetailsFlow(results: Flow<GetClientDetailsResult>) = apply {
            coEvery { observeClientDetails(any(), any()) } returns results
        }

        fun withDeleteDeviceResult(result: DeleteClientResult) = apply {
            coEvery { deleteClientUseCase(any()) } returns result
        }

        fun withRequiredMockSetup(userId: UserId = currentUserId) = apply {
            navigationArgs = DeviceDetailsViewModelArgs(
                userId = userId,
                clientId = CLIENT_ID
            )
        }

        fun withE2eiCertificate(result: GetMLSClientIdentityResult) = apply {
            coEvery { getE2eiCertificate(any()) } returns result
        }

        fun arrange() = this to viewModel

        companion object {
            val CLIENT_ID = TestClient.CLIENT.id
            val MLS_CLIENT_IDENTITY_WITH_VALID_E2EI = MLSClientIdentity(
                clientId = QualifiedClientID(ClientId(""), UserId("", "")),
                e2eiStatus = MLSClientE2EIStatus.VALID,
                thumbprint = "thumbprint",
                credentialType = MLSCredentialsType.X509,
                x509Identity = X509Identity(
                    handle = Handle("", "", ""),
                    displayName = "",
                    domain = "",
                    certificate = "",
                    serialNumber = "e5:d5:e6:75:7e:04:86:07:14:3c:a0:ed:9a:8d:e4:fd",
                    notBefore = Instant.DISTANT_PAST,
                    notAfter = Instant.DISTANT_FUTURE
                )
            )
            val MLS_CLIENT_IDENTITY_WITHOUT_E2EI = MLSClientIdentity(
                clientId = QualifiedClientID(ClientId(""), UserId("", "")),
                e2eiStatus = MLSClientE2EIStatus.NOT_ACTIVATED,
                thumbprint = "thumbprint",
                credentialType = MLSCredentialsType.BASIC,
                x509Identity = null
            )
        }
    }
}
