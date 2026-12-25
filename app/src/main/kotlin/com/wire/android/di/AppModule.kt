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

package com.wire.android.di

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.location.Geocoder
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import com.wire.android.BuildConfig
import com.wire.android.emm.ManagedConfigurationsManager
import com.wire.android.feature.analytics.AnonymousAnalyticsManager
import com.wire.android.feature.analytics.AnonymousAnalyticsManagerImpl
import com.wire.android.mapper.MessageResourceProvider
import com.wire.android.ui.analytics.AnalyticsConfiguration
import com.wire.android.ui.debug.securityproviders.AppPathsProvider
import com.wire.android.ui.debug.securityproviders.NetworkDiagnosticsProvider
import com.wire.android.ui.home.messagecomposer.location.LocationPickerParameters
import com.wire.android.util.CurrentTimeProvider
import com.wire.android.util.GetMediaMetadataUseCase
import com.wire.android.util.GetMediaMetadataUseCaseImpl
import com.wire.android.util.ImageUtil
import com.wire.android.util.dispatchers.DefaultDispatcherProvider
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.android.util.isWebsocketEnabledByDefault
import com.wire.android.util.ui.AndroidUiTextResolver
import com.wire.android.util.ui.UiTextResolver
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.data.id.QualifiedIdMapper
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.asset.AudioNormalizedLoudnessBuilder
import com.wire.kalium.logic.util.RandomPassword
import com.wire.kalium.network.NetworkStateObserver
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.Named
import dev.zacsweers.metro.Qualifier
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.SingleIn

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class CurrentAppVersion

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class NoSession

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultWebSocketEnabledByDefault

@BindingContainer
@Suppress("TooManyFunctions")
object AppModule {

    @CurrentAppVersion
    @Provides
    fun provideCurrentAppVersion(): Int = BuildConfig.VERSION_CODE

    @SingleIn(AppScope::class)
    @Provides
    fun providesApplicationContext(@ApplicationContext appContext: Context): Context = appContext

    @SingleIn(AppScope::class)
    @Provides
    fun provideDefaultDispatchers(): DispatcherProvider = DefaultDispatcherProvider()

    @Provides
    fun provideMessageResourceProvider(): MessageResourceProvider = MessageResourceProvider()

    @SingleIn(AppScope::class)
    @Provides
    fun provideUiTextResolver(@ApplicationContext appContext: Context): UiTextResolver =
        AndroidUiTextResolver(appContext)

    @Provides
    fun provideNotificationManagerCompat(appContext: Context): NotificationManagerCompat =
        NotificationManagerCompat.from(appContext)

    @Provides
    fun provideNotificationManager(appContext: Context): NotificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Provides
    fun provideAlarmManager(appContext: Context): AlarmManager =
        appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    @Provides
    fun provideMusicMediaPlayer(): MediaPlayer {
        return MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
        }
    }

    @SingleIn(AppScope::class)
    @Provides
    fun provideCurrentTimeProvider(): CurrentTimeProvider = CurrentTimeProvider.Default

    @Provides
    fun provideGeocoder(appContext: Context): Geocoder = Geocoder(appContext)

    @Provides
    fun provideLocationPickerParameters(): LocationPickerParameters = LocationPickerParameters()

    @Provides
    fun provideAnalyticsConfiguration(): AnalyticsConfiguration =
        if (BuildConfig.ANALYTICS_ENABLED) AnalyticsConfiguration.Enabled else AnalyticsConfiguration.Disabled

    @Provides
    fun provideAnonymousAnalyticsManager(): AnonymousAnalyticsManager = AnonymousAnalyticsManagerImpl

    @Provides
    fun provideAudioManager(@ApplicationContext context: Context): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Provides
    @Named("useNewLoginForDefaultBackend")
    fun provideUseNewLoginForDefaultBackend(): Boolean = BuildConfig.USE_NEW_LOGIN_FOR_DEFAULT_BACKEND

    @Provides
    @Named("offlineFilesEnabled")
    fun provideOfflineFilesEnabled(): Boolean = BuildConfig.OFFLINE_FILES_ENABLED

    @Provides
    @Named("drivePermissionsEnabled")
    fun provideDrivePermissionsEnabled(): Boolean = BuildConfig.DRIVE_PERMISSIONS_ENABLED

    @Provides
    @Named("driveOffboardingEnabled")
    fun provideDriveOffboardingEnabled(): Boolean = BuildConfig.DRIVE_OFFBOARDING_ENABLED

    @Provides
    @Named("driveDirectUploadEnabled")
    fun provideDriveDirectUploadEnabled(): Boolean = BuildConfig.DRIVE_DIRECT_UPLOAD_ENABLED

    @Provides
    @Named("driveBulkActionsEnabled")
    fun provideDriveBulkActionsEnabled(): Boolean = BuildConfig.DRIVE_BULK_ACTIONS_ENABLED

    @Provides
    @Named("driveOfflineEnabled")
    fun provideDriveOfflineEnabled(): Boolean = BuildConfig.DRIVE_OFFLINE_ENABLED

    @Provides
    @Named("driveBulkRestoreEnabled")
    fun provideDriveBulkRestoreEnabled(): Boolean = BuildConfig.DRIVE_BULK_RESTORE_ENABLED

    @Provides
    @Named("inAppImageViewerEnabled")
    fun provideInAppImageViewerEnabled(): Boolean = BuildConfig.IN_APP_IMAGE_VIEWER_ENABLED

    @Provides
    @Named("everyoneMentionEnabled")
    fun provideEveryoneMentionEnabled(): Boolean = BuildConfig.EVERYONE_MENTION_ENABLED

    @Provides
    fun provideGetMediaMetadataUseCase(): GetMediaMetadataUseCase = GetMediaMetadataUseCaseImpl()

    @Provides
    fun provideAppPathsProvider(@ApplicationContext context: Context, @CurrentAccount currentAccount: UserId): AppPathsProvider =
        AppPathsProvider(
            context = context,
            currentAccount = currentAccount
        )

    @Provides
    fun provideNetworkDiagnosticsProvider(@ApplicationContext context: Context): NetworkDiagnosticsProvider =
        NetworkDiagnosticsProvider(context = context)

    @Provides
    fun provideNetworkStateObserver(@KaliumCoreLogic coreLogic: CoreLogic): NetworkStateObserver = coreLogic.networkStateObserver

    /** Qualified because the included global scope has an internal member of the same type, which Metro also sees. */
    @KaliumCoreLogic
    @Provides
    fun provideAudioNormalizedLoudnessBuilder(@KaliumCoreLogic coreLogic: CoreLogic): AudioNormalizedLoudnessBuilder =
        coreLogic.audioNormalizedLoudnessBuilder

    @NoSession
    @SingleIn(AppScope::class)
    @Provides
    fun provideNoSessionQualifiedIdMapper(): QualifiedIdMapper = QualifiedIdMapper(null)

    @SingleIn(AppScope::class)
    @Provides
    fun provideWorkManager(@ApplicationContext applicationContext: Context): WorkManager = WorkManager.getInstance(applicationContext)

    @DefaultWebSocketEnabledByDefault
    @Provides
    fun provideDefaultWebSocketEnabledByDefault(
        @ApplicationContext context: Context,
        managedConfigurationsManager: ManagedConfigurationsManager
    ): Boolean = isWebsocketEnabledByDefault(
        context,
        managedConfigurationsManager.persistentWebSocketEnforcedByMDM.value
    )

    @Provides
    fun provideImageUtil(): ImageUtil = ImageUtil

    @Provides
    fun provideRandomPassword(): RandomPassword = RandomPassword()
}
