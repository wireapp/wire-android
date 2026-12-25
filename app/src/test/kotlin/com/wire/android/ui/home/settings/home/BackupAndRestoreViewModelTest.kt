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

package com.wire.android.ui.home.settings.home

import android.net.Uri
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.core.net.toUri
import com.wire.android.config.SnapshotExtension
import com.wire.android.config.TestDispatcherProvider
import com.wire.android.datastore.UserDataStore
import com.wire.android.datastore.UserDataStoreProvider
import com.wire.android.framework.FakeKaliumFileSystem
import com.wire.android.framework.TestUser
import com.wire.android.ui.home.settings.backup.BackupAndRestoreState
import com.wire.android.ui.home.settings.backup.BackupAndRestoreViewModel
import com.wire.android.ui.home.settings.backup.BackupCreationProgress
import com.wire.android.ui.home.settings.backup.BackupRestoreProgress
import com.wire.android.ui.home.settings.backup.MPBackupSettings
import com.wire.android.ui.home.settings.backup.PasswordValidation
import com.wire.android.ui.home.settings.backup.RestoreFileValidation
import com.wire.android.util.FileManager
import com.wire.kalium.common.error.CoreFailure
import com.wire.kalium.logic.feature.auth.ValidatePasswordResult
import com.wire.kalium.logic.feature.auth.ValidatePasswordUseCase
import com.wire.kalium.logic.feature.backup.BackupFileFormat
import com.wire.kalium.logic.feature.backup.CreateBackupResult
import com.wire.kalium.logic.feature.backup.CreateMPBackupUseCase
import com.wire.kalium.logic.feature.backup.RestoreBackupResult
import com.wire.kalium.logic.feature.backup.RestoreBackupResult.BackupRestoreFailure.BackupIOFailure
import com.wire.kalium.logic.feature.backup.RestoreBackupResult.BackupRestoreFailure.IncompatibleBackup
import com.wire.kalium.logic.feature.backup.RestoreBackupResult.BackupRestoreFailure.InvalidPassword
import com.wire.kalium.logic.feature.backup.RestoreBackupResult.BackupRestoreFailure.InvalidUserId
import com.wire.kalium.logic.feature.backup.RestoreBackupResult.Failure
import com.wire.kalium.logic.feature.backup.RestoreMPBackupUseCase
import com.wire.kalium.logic.feature.backup.VerifyBackupResult
import com.wire.kalium.logic.feature.backup.VerifyBackupUseCase
import com.wire.kalium.logic.feature.backup.legacy.CreateLegacyBackupUseCase
import com.wire.kalium.logic.feature.backup.legacy.RestoreLegacyBackupUseCase
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.time.Instant
import okio.IOException
import okio.Path.Companion.toPath
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val BACKUP_ARCHIVE_NAME = "some-backup.zip"

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(SnapshotExtension::class)
class BackupAndRestoreViewModelTest {

    private val dispatcher = TestDispatcherProvider()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher.main())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun givenAnEmptyPassword_whenCreatingABackup_thenItCreatesItSuccessfully() = runTest {
        // Given
        val emptyPassword = ""
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withValidPassword()
            .withSuccessfulCreation(emptyPassword)
            .arrange()
        backupAndRestoreViewModel.createBackupPasswordState.setTextAndPlaceCursorAtEnd(emptyPassword)

        // When
        backupAndRestoreViewModel.createBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupCreationProgress is BackupCreationProgress.Finished)
        assertFalse(backupAndRestoreViewModel.latestCreatedBackup?.isEncrypted!!)
        coVerify(exactly = 1) { arrangement.createMpBackupFile(password = emptyPassword, any()) }
    }

    @Test
    fun givenANonEmptyPassword_whenCreatingABackup_thenItCreatesItSuccessfully() = runTest(dispatcher.default()) {
        // Given
        val password = "mayTh3ForceBeWIthYou"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withValidPassword()
            .withSuccessfulCreation(password)
            .arrange()
        backupAndRestoreViewModel.createBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.createBackup()
        advanceUntilIdle()

        // Then
        assertInstanceOf(BackupCreationProgress.Finished::class.java, backupAndRestoreViewModel.state.backupCreationProgress)
        assertTrue(backupAndRestoreViewModel.latestCreatedBackup?.isEncrypted!!)
        coVerify(exactly = 1) { arrangement.createMpBackupFile(password = password, any()) }
    }

    @Test
    fun givenAnEmptyPassword_whenValidating_thenItUpdatePasswordStateToValid() = runTest(dispatcher.default()) {
        // Given
        val password = ""
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withInvalidPassword()
            .arrange()

        // When
        backupAndRestoreViewModel.validateBackupCreationPassword(password)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.passwordValidation.isValid)
        coVerify(exactly = 0) { arrangement.validatePassword(any()) }
    }

    @Test
    fun givenANonEmptyPassword_whenItIsInvalid_thenItUpdatePasswordValidationState() = runTest(dispatcher.default()) {
        // Given
        val password = "mayTh3ForceBeWIthYou"
        val (_, backupAndRestoreViewModel) = Arrangement()
            .withInvalidPassword()
            .arrange()

        // When
        backupAndRestoreViewModel.validateBackupCreationPassword(password)
        advanceUntilIdle()

        // Then
        assert(!backupAndRestoreViewModel.state.passwordValidation.isValid)
    }

    @Test
    fun givenANonEmptyPassword_whenItIsValid_thenItUpdatePasswordValidationState() = runTest(dispatcher.default()) {
        // Given
        val password = "mayTh3ForceBeWIthYou_"
        val (_, backupAndRestoreViewModel) = Arrangement()
            .withValidPassword()
            .arrange()

        // When
        backupAndRestoreViewModel.validateBackupCreationPassword(password)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.passwordValidation.isValid)
    }

    @Test
    fun givenANonEmptyPassword_whenCreatingABackupWithAGivenError_thenItReturnsAFailure() = runTest {
        // Given
        val password = "mayTh3ForceBeWIthYou"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withValidPassword()
            .withFailedCreation(password)
            .arrange()
        backupAndRestoreViewModel.createBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.createBackup()
        advanceUntilIdle()

        // Then
        assertEquals(BackupCreationProgress.Failed, backupAndRestoreViewModel.state.backupCreationProgress)
        assert(backupAndRestoreViewModel.latestCreatedBackup == null)
        coVerify(exactly = 1) { arrangement.createMpBackupFile(password = password, any()) }
    }

    @Test
    fun givenACreatedBackup_whenSharingIt_thenTheStateIsResetButKeepsTheLastBackupDate() = runTest {
        // Given
        val storedBackup = BackupAndRestoreState.CreatedBackup("backupFilePath".toPath(), "backupName.zip", true)
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withPreviouslyCreatedBackup(storedBackup)
            .withUpdateLastBackupData()
            .arrange()

        // When
        backupAndRestoreViewModel.shareBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.latestCreatedBackup == storedBackup)
        assertEquals(
            BackupAndRestoreState.INITIAL_STATE.copy(
                lastBackupData = backupAndRestoreViewModel.state.lastBackupData
            ),
            backupAndRestoreViewModel.state
        )
        coVerify(exactly = 1) {
            arrangement.fileManager.shareWithExternalApp(
                storedBackup.path,
                storedBackup.assetName,
                any()
            )
        }
        coVerify {
            arrangement.userDataStore.setLastBackupDateSeconds(any())
        }
    }

    @Test
    fun givenACreatedBackup_whenSavingIt_thenTheStateIsResetButKeepsTheLastBackupDate() = runTest(dispatcher.default()) {
        // Given
        val storedBackup = BackupAndRestoreState.CreatedBackup("backupFilePath".toPath(), "backupName.zip", true)
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withPreviouslyCreatedBackup(storedBackup)
            .withUpdateLastBackupData()
            .arrange()
        val backupUri = "some-backup".toUri()

        // When
        backupAndRestoreViewModel.saveBackup(backupUri)
        advanceUntilIdle()

        // Then
        assertNull(backupAndRestoreViewModel.latestCreatedBackup)
        assertEquals(
            BackupAndRestoreState.INITIAL_STATE.copy(lastBackupData = backupAndRestoreViewModel.state.lastBackupData),
            backupAndRestoreViewModel.state
        )
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToUri(
                storedBackup.path,
                backupUri,
                any()
            )
        }
        coVerify(exactly = 1) {
            arrangement.userDataStore.setLastBackupDateSeconds(any())
        }
    }

    @Test
    fun givenACreatedBackupArchive_whenSavingIt_thenTheCreateWorkdirIsDeleted() = runTest(dispatcher.default()) {
        // Given
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withUpdateLastBackupData()
            .withArchiveInCreateWorkdir()
            .arrange()

        // When
        backupAndRestoreViewModel.saveBackup("some-backup".toUri())
        advanceUntilIdle()

        // Then
        assertFalse(arrangement.fakeKaliumFileSystem.exists(arrangement.workdirPath))
    }

    @Test
    fun givenACreatedBackupArchive_whenSharingIt_thenTheArchiveIsKept() = runTest {
        // Given
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withUpdateLastBackupData()
            .withArchiveInCreateWorkdir()
            .arrange()

        // When
        backupAndRestoreViewModel.shareBackup()
        advanceUntilIdle()

        // Then
        assertTrue(arrangement.fakeKaliumFileSystem.exists(arrangement.workdirPath / BACKUP_ARCHIVE_NAME))
        assertNotNull(backupAndRestoreViewModel.latestCreatedBackup)
    }

    @Test
    fun givenALegacyArchiveInTheCacheRoot_whenSavingIt_thenOtherCacheFilesAreKept() = runTest(dispatcher.default()) {
        // Given
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withUpdateLastBackupData()
            .withLegacyArchiveInCacheRoot()
            .arrange()

        // When
        backupAndRestoreViewModel.saveBackup("some-backup".toUri())
        advanceUntilIdle()

        // Then
        assertTrue(arrangement.fakeKaliumFileSystem.exists(arrangement.otherCacheFilePath))
    }

    @Test
    fun givenANonEncryptedBackup_whenChoosingIt_thenTheRestoreProgressUpdatesCorrectly() = runTest(dispatcher.default()) {
        // Given
        val isBackupEncrypted = false
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withSuccessfulDBImport(isBackupEncrypted)
            .arrange()
        val backupUri = "some-backup".toUri()

        // When
        backupAndRestoreViewModel.chooseBackupFileToRestore(backupUri)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Finished)
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.ValidNonEncryptedBackup)
        assert(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToPath(backupUri, backupAndRestoreViewModel.latestImportedBackupTempPath, any())
        }
    }

    @Test
    fun givenAStoredEncryptedBackup_whenChoosingIt_thenTheRequirePasswordDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val isBackupEncrypted = true
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withSuccessfulDBImport(isBackupEncrypted)
            .arrange()
        val backupUri = "some-backup".toUri()

        // When
        backupAndRestoreViewModel.chooseBackupFileToRestore(backupUri)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.PasswordRequired)
        assert(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToPath(backupUri, backupAndRestoreViewModel.latestImportedBackupTempPath, any())
        }
    }

    @Test
    fun givenAStoredBackup_whenThereIsAnErrorVerifyingItsEncryption_thenTheRightErrorDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withFailedBackupVerification()
            .arrange()
        val backupUri = "some-backup".toUri()

        // When
        backupAndRestoreViewModel.chooseBackupFileToRestore(backupUri)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.IncompatibleBackup)
        assert(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToPath(backupUri, backupAndRestoreViewModel.latestImportedBackupTempPath, any())
        }
    }

    @Test
    fun givenAStoredBackup_whenThereIsAnErrorImportingTheDB_thenTheRightErrorDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val backupUri = "some-backup".toUri()
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withFailedDBImport()
            .arrange()

        // When
        backupAndRestoreViewModel.chooseBackupFileToRestore(backupUri)
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.IncompatibleBackup)
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Failed)
        assert(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToPath(backupUri, backupAndRestoreViewModel.latestImportedBackupTempPath, any())
        }
    }

    @Test
    fun givenARestoreDialogShown_whenDismissingIt_thenTheTempImportedBackupPathIsDeleted() = runTest(dispatcher.default()) {
        // Given
        val mockUri = "some-backup"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withSuccessfulDBImport(false)
            .arrange()
        val backupUri = mockUri.toUri()

        // When
        backupAndRestoreViewModel.chooseBackupFileToRestore(backupUri)
        advanceUntilIdle()
        backupAndRestoreViewModel.dismissBackupRestore()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.Initial)
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.InProgress(0f))
        assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.NotVerified)
        assert(!arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.fileManager.copyToPath(backupUri, backupAndRestoreViewModel.latestImportedBackupTempPath, any())
        }
    }

    @Test
    fun givenMultiplatformRestoreInProgress_whenCancelling_thenWaitsForCurrentPageBeforeCleanup() = runTest(dispatcher.default()) {
        val pageStarted = CompletableDeferred<Unit>()
        val finishPage = CompletableDeferred<Unit>()
        val progressCallback = slot<(Float) -> Unit>()
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withCancellableMultiplatformRestore(pageStarted, finishPage, progressCallback)
            .arrange()

        backupAndRestoreViewModel.restorePasswordProtectedBackup()
        advanceTimeBy(BackupAndRestoreViewModel.SMALL_DELAY + 1)
        runCurrent()
        pageStarted.await()

        backupAndRestoreViewModel.cancelBackupRestore()
        backupAndRestoreViewModel.cancelBackupRestore()
        runCurrent()

        assertEquals(BackupRestoreProgress.Cancelling, backupAndRestoreViewModel.state.backupRestoreProgress)
        assertTrue(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))

        progressCallback.captured(0.75f)
        assertEquals(BackupRestoreProgress.Cancelling, backupAndRestoreViewModel.state.backupRestoreProgress)

        finishPage.complete(Unit)
        advanceUntilIdle()

        assertEquals(BackupRestoreProgress.Cancelled, backupAndRestoreViewModel.state.backupRestoreProgress)
        assertFalse(arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
    }

    @Test
    fun givenLegacyRestoreInProgress_whenCancelling_thenCancellationIsIgnored() = runTest(dispatcher.default()) {
        val (_, backupAndRestoreViewModel) = Arrangement().arrange()
        backupAndRestoreViewModel.state = backupAndRestoreViewModel.state.copy(
            backupFileFormat = BackupFileFormat.ANDROID,
            backupRestoreProgress = BackupRestoreProgress.InProgress(0.5f),
        )

        backupAndRestoreViewModel.cancelBackupRestore()
        advanceUntilIdle()

        assertEquals(BackupRestoreProgress.InProgress(0.5f), backupAndRestoreViewModel.state.backupRestoreProgress)
    }

    @Test
    fun givenAPasswordEncryptedBackup_whenRestoringIt_thenTheCorrectSuccessDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val password = "some-password"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withSuccessfulBackupRestore()
            .withRequestedPasswordDialog()
            .arrange()
        backupAndRestoreViewModel.restoreBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.restorePasswordProtectedBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Finished)
        assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.Valid)
        assert(!arrangement.fakeKaliumFileSystem.exists(backupAndRestoreViewModel.latestImportedBackupTempPath))
        coVerify(exactly = 1) {
            arrangement.importBackup(any(), password)
        }
    }

    @Test
    fun givenAPasswordEncryptedBackup_whenRestoringWithWrongPassword_thenTheCorrectErrorDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val password = "some-password"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withFailedDBImport(Failure(InvalidPassword))
            .withRequestedPasswordDialog()
            .arrange()
        backupAndRestoreViewModel.restoreBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.restorePasswordProtectedBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Failed)
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.PasswordRequired)
        assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.NotValid)
        coVerify(exactly = 1) {
            arrangement.importBackup(any(), password)
        }
    }

    @Test
    fun givenAPasswordEncryptedBackup_whenRestoringAnInvalidUserIdBackup_thenTheCorrectErrorDialogIsShown() =
        runTest(dispatcher.default()) {
            // Given
            val password = "some-password"
            val (arrangement, backupAndRestoreViewModel) = Arrangement()
                .withFailedDBImport(Failure(InvalidUserId))
                .withRequestedPasswordDialog()
                .arrange()
            backupAndRestoreViewModel.restoreBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

            // When
            backupAndRestoreViewModel.restorePasswordProtectedBackup()
            advanceUntilIdle()

            // Then
            assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Failed)
            assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.WrongBackup)
            assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.Valid)
            coVerify(exactly = 1) {
                arrangement.importBackup(any(), password)
            }
        }

    @Test
    fun givenAPasswordEncryptedBackup_whenRestoringAnIncompatibleBackup_thenTheCorrectErrorDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val password = "some-password"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withFailedDBImport(Failure(IncompatibleBackup("old format backup")))
            .withRequestedPasswordDialog()
            .arrange()
        backupAndRestoreViewModel.restoreBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.restorePasswordProtectedBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Failed)
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.IncompatibleBackup)
        assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.Valid)
        coVerify(exactly = 1) {
            arrangement.importBackup(any(), password)
        }
    }

    @Test
    fun givenAPasswordEncryptedBackup_whenRestoringABackupWithAnIOError_thenTheCorrectErrorDialogIsShown() = runTest(dispatcher.default()) {
        // Given
        val password = "some-password"
        val (arrangement, backupAndRestoreViewModel) = Arrangement()
            .withFailedDBImport(Failure(BackupIOFailure("IO error")))
            .withRequestedPasswordDialog()
            .withValidPassword()
            .arrange()
        backupAndRestoreViewModel.restoreBackupPasswordState.setTextAndPlaceCursorAtEnd(password)

        // When
        backupAndRestoreViewModel.restorePasswordProtectedBackup()
        advanceUntilIdle()

        // Then
        assert(backupAndRestoreViewModel.state.backupRestoreProgress == BackupRestoreProgress.Failed)
        assert(backupAndRestoreViewModel.state.restoreFileValidation == RestoreFileValidation.GeneralFailure)
        assert(backupAndRestoreViewModel.state.restorePasswordValidation == PasswordValidation.Valid)
        coVerify(exactly = 1) {
            arrangement.importBackup(any(), password)
        }
    }

    private inner class Arrangement {

        init {
            // Tests setup
            MockKAnnotations.init(this, relaxUnitFun = true)
            val mockUri = mockk<Uri>()
            mockkStatic(Uri::class)
            withGetLastBackupDateSeconds()
            every { Uri.parse("some-backup") } returns mockUri
            every { userDataStoreProvider.getOrCreate(TestUser.SELF_USER.id) } returns userDataStore
            coEvery { importBackup(any(), any()) } returns RestoreBackupResult.Success
            coEvery { createMpBackupFile(any(), any()) } returns CreateBackupResult.Success("".toPath(), "")
            coEvery { verifyBackup(any()) } returns VerifyBackupResult.Success(BackupFileFormat.ANDROID, true)
        }

        @MockK
        lateinit var importBackup: RestoreLegacyBackupUseCase

        @MockK
        lateinit var importMpBackup: RestoreMPBackupUseCase

        @MockK
        lateinit var createMpBackupFile: CreateMPBackupUseCase

        @MockK
        lateinit var createBackupFile: CreateLegacyBackupUseCase

        @MockK
        private lateinit var verifyBackup: VerifyBackupUseCase

        @MockK
        lateinit var validatePassword: ValidatePasswordUseCase

        @MockK
        lateinit var fileManager: FileManager

        @MockK
        lateinit var userDataStore: UserDataStore

        @MockK
        lateinit var userDataStoreProvider: UserDataStoreProvider

        val fakeKaliumFileSystem = FakeKaliumFileSystem()

        private val viewModel = BackupAndRestoreViewModel(
            importBackup = importBackup,
            importMpBackup = importMpBackup,
            createMpBackupFile = createMpBackupFile,
            verifyBackup = verifyBackup,
            kaliumFileSystem = fakeKaliumFileSystem,
            dispatcher = dispatcher,
            fileManager = fileManager,
            validatePassword = validatePassword,
            userDataStoreProvider = userDataStoreProvider,
            selfUserId = TestUser.SELF_USER.id,
            createBackupFile = createBackupFile,
            mpBackupSettings = MPBackupSettings.Enabled,
        )

        fun withSuccessfulCreation(password: String) = apply {
            val backupFilePath = "some-file-path".toPath()
            val backupName = "some-backup.zip"
            coEvery { createMpBackupFile(eq(password)) {} } returns CreateBackupResult.Success(backupFilePath, backupName)
        }

        fun withFailedCreation(password: String) = apply {
            coEvery {
                createMpBackupFile(eq(password), any())
            } returns CreateBackupResult.Failure(CoreFailure.Unknown(IOException("Some db error")))
        }

        fun withPreviouslyCreatedBackup(backup: BackupAndRestoreState.CreatedBackup) = apply {
            viewModel.latestCreatedBackup = backup
            viewModel.state = viewModel.state.copy(backupCreationProgress = BackupCreationProgress.Finished(backup.assetName))
        }

        val workdirPath = fakeKaliumFileSystem.tempFilePath("some-backup-create-workdir")
        val otherCacheFilePath = fakeKaliumFileSystem.tempFilePath("other-file.tmp")

        fun withArchiveInCreateWorkdir() = apply {
            fakeKaliumFileSystem.createDirectories(workdirPath)
            val archivePath = workdirPath / BACKUP_ARCHIVE_NAME
            fakeKaliumFileSystem.sink(archivePath).buffer().use { it.write("backupData".toByteArray()) }
            withPreviouslyCreatedBackup(BackupAndRestoreState.CreatedBackup(archivePath, BACKUP_ARCHIVE_NAME, false))
        }

        fun withLegacyArchiveInCacheRoot() = apply {
            val archivePath = fakeKaliumFileSystem.tempFilePath(BACKUP_ARCHIVE_NAME)
            fakeKaliumFileSystem.sink(archivePath).buffer().use { it.write("backupData".toByteArray()) }
            fakeKaliumFileSystem.sink(otherCacheFilePath).buffer().use { it.write("other".toByteArray()) }
            withPreviouslyCreatedBackup(BackupAndRestoreState.CreatedBackup(archivePath, BACKUP_ARCHIVE_NAME, false))
        }

        fun withSuccessfulBackupRestore() = apply {
            viewModel.latestImportedBackupTempPath =
                fakeKaliumFileSystem.tempFilePath(BackupAndRestoreViewModel.TEMP_IMPORTED_BACKUP_FILE_NAME)
            coEvery { importBackup(any(), any()) } returns RestoreBackupResult.Success
        }

        fun withCancellableMultiplatformRestore(
            pageStarted: CompletableDeferred<Unit>,
            finishPage: CompletableDeferred<Unit>,
            progressCallback: io.mockk.CapturingSlot<(Float) -> Unit>,
        ) = apply {
            viewModel.latestImportedBackupTempPath =
                fakeKaliumFileSystem.tempFilePath(BackupAndRestoreViewModel.TEMP_IMPORTED_BACKUP_FILE_NAME)
            fakeKaliumFileSystem.sink(viewModel.latestImportedBackupTempPath).buffer().use {
                it.write("someBackupData".toByteArray())
            }
            viewModel.state = viewModel.state.copy(
                backupFileFormat = BackupFileFormat.MULTIPLATFORM,
                restoreFileValidation = RestoreFileValidation.PasswordRequired,
            )
            coEvery { importMpBackup(any(), any(), capture(progressCallback)) } coAnswers {
                pageStarted.complete(Unit)
                withContext(NonCancellable) {
                    finishPage.await()
                }
                RestoreBackupResult.Success
            }
        }

        fun withRequestedPasswordDialog() = apply {
            viewModel.state = viewModel.state.copy(restoreFileValidation = RestoreFileValidation.PasswordRequired)
        }

        fun withSuccessfulDBImport(isEncrypted: Boolean) = apply {
            coEvery { fileManager.copyToPath(any(), any(), any()) } returns (100L).also {
                viewModel.latestImportedBackupTempPath =
                    fakeKaliumFileSystem.tempFilePath(BackupAndRestoreViewModel.TEMP_IMPORTED_BACKUP_FILE_NAME)
                fakeKaliumFileSystem.sink(viewModel.latestImportedBackupTempPath).buffer().use {
                    it.write("someBackupData".toByteArray())
                }
            }

            coEvery { verifyBackup(any()) } returns
                    VerifyBackupResult.Success(
                        format = BackupFileFormat.ANDROID,
                        isEncrypted = isEncrypted
                    )
            coEvery { importBackup(any(), any()) } returns RestoreBackupResult.Success
        }

        fun withFailedBackupVerification() = apply {
            coEvery { fileManager.copyToPath(any(), any(), any()) } returns (100L).also {
                viewModel.latestImportedBackupTempPath =
                    fakeKaliumFileSystem.tempFilePath(BackupAndRestoreViewModel.TEMP_IMPORTED_BACKUP_FILE_NAME)
                fakeKaliumFileSystem.sink(viewModel.latestImportedBackupTempPath).buffer().use {
                    it.write("someBackupData".toByteArray())
                }
            }

            coEvery { verifyBackup(any()) } returns VerifyBackupResult.Failure.InvalidBackupFile
        }

        fun withFailedDBImport(error: Failure = Failure(IncompatibleBackup("DB failed to import"))) = apply {
            coEvery { fileManager.copyToPath(any(), any(), any()) } returns (100L).also {
                viewModel.latestImportedBackupTempPath =
                    fakeKaliumFileSystem.tempFilePath(BackupAndRestoreViewModel.TEMP_IMPORTED_BACKUP_FILE_NAME)
                fakeKaliumFileSystem.sink(viewModel.latestImportedBackupTempPath).buffer().use {
                    it.write("someBackupData".toByteArray())
                }
            }

            coEvery { verifyBackup(any()) } returns VerifyBackupResult.Success(
                format = BackupFileFormat.ANDROID,
                isEncrypted = false
            )
            coEvery { importBackup(any(), any()) } returns error
        }

        fun withValidPassword() = apply {
            every { validatePassword(any()) } returns ValidatePasswordResult.Valid
        }

        fun withInvalidPassword() = apply {
            every { validatePassword(any()) } returns ValidatePasswordResult.Invalid()
        }

        fun withUpdateLastBackupData() = apply {
            coEvery { userDataStore.setLastBackupDateSeconds(any()) } returns Unit
        }

        fun withGetLastBackupDateSeconds(result: Flow<Long?> = flowOf(Instant.DISTANT_PAST.epochSeconds)) = apply {
            coEvery { userDataStore.lastBackupDateSeconds() } returns result
        }

        fun arrange() = this to viewModel
    }
}
