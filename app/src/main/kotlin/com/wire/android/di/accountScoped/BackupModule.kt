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
package com.wire.android.di.accountScoped

import com.wire.android.BuildConfig
import com.wire.android.di.CurrentAccount
import com.wire.android.di.KaliumCoreLogic
import com.wire.android.ui.home.settings.backup.MPBackupSettings
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.backup.CreateObfuscatedCopyUseCase
import com.wire.kalium.logic.feature.backup.VerifyBackupUseCase
import com.wire.kalium.logic.feature.backup.legacy.CreateLegacyBackupUseCase
import com.wire.kalium.logic.feature.backup.legacy.LegacyBackupScope
import com.wire.kalium.logic.feature.backup.legacy.RestoreLegacyBackupUseCase
import com.wire.kalium.logic.feature.backup.legacy.legacyBackup
import com.wire.kalium.util.DelicateKaliumApi
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides

@BindingContainer
class BackupModule {

    @Provides
    fun provideBackupScope(@KaliumCoreLogic coreLogic: CoreLogic, @CurrentAccount currentAccount: UserId): LegacyBackupScope =
        coreLogic.getSessionScope(currentAccount).legacyBackup

    @Provides
    fun provideCreateBackupUseCase(backupScope: LegacyBackupScope): CreateLegacyBackupUseCase =
        backupScope.create

    @Provides
    fun provideVerifyBackupUseCase(backupScope: LegacyBackupScope): VerifyBackupUseCase =
        backupScope.verify

    @Provides
    fun provideRestoreBackupUseCase(backupScope: LegacyBackupScope): RestoreLegacyBackupUseCase =
        backupScope.restore

    @Provides
    fun provideMpBackupSettings(): MPBackupSettings = if (BuildConfig.ENABLE_CROSSPLATFORM_BACKUP) {
        MPBackupSettings.Enabled
    } else {
        MPBackupSettings.Disabled
    }

    @OptIn(DelicateKaliumApi::class)
    @Provides
    fun provideOnboardingBackupUseCase(
        @KaliumCoreLogic coreLogic: CoreLogic,
        @CurrentAccount currentAccount: UserId,
    ): CreateObfuscatedCopyUseCase = coreLogic.getSessionScope(currentAccount).debug.createObfuscatedCopy
}
