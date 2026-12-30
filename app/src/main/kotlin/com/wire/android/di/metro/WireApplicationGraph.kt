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
package com.wire.android.di.metro

import android.content.Context
import com.wire.android.WireApplication
import com.wire.android.di.ApplicationContext
import com.wire.android.di.KaliumCoreLogic
import com.wire.android.di.AppModule
import com.wire.android.di.CoroutinesDispatchersModule
import com.wire.android.di.CoroutinesScopesModule
import com.wire.android.di.LogWriterModule
import com.wire.android.di.ManagedConfigurationsModule
import com.wire.android.di.createCoreLogic
import com.wire.android.di.createKaliumConfigs
import com.wire.android.notification.broadcastreceivers.DriveUploadActionReceiver
import com.wire.android.notification.broadcastreceivers.EndOngoingCallReceiver
import com.wire.android.notification.broadcastreceivers.IncomingCallActionReceiver
import com.wire.android.notification.broadcastreceivers.MeetingReminderReceiver
import com.wire.android.notification.broadcastreceivers.NotificationReplyReceiver
import com.wire.android.notification.broadcastreceivers.PlayPauseAudioMessageReceiver
import com.wire.android.notification.broadcastreceivers.StopAudioMessageReceiver
import com.wire.android.services.CallService
import com.wire.android.services.OfflineDownloadService
import com.wire.android.services.PendingMessagesForegroundService
import com.wire.android.services.PersistentWebSocketService
import com.wire.android.services.PlayingAudioMessageService
import com.wire.android.ui.AppLockActivity
import com.wire.android.ui.edit.OnlineEditorActivity
import com.wire.android.ui.WireActivity
import com.wire.android.ui.debug.StartServiceReceiver
import com.wire.android.ui.calling.CallActivity
import com.wire.android.ui.calling.ongoing.OngoingCallActivity
import com.wire.android.util.NetworkUtil
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.android.workmanager.WireWorkerFactory
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.GlobalKaliumScope
import com.wire.kalium.logic.feature.session.SessionScope
import com.wire.kalium.logic.featureFlags.KaliumConfigs
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Includes
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.createGraphFactory
import dev.zacsweers.metrox.viewmodel.ViewModelGraph

@DependencyGraph(
    scope = AppScope::class,
    bindingContainers = [
        AppModule::class,
        ManagedConfigurationsModule::class,
        LogWriterModule::class,
        CoroutinesScopesModule::class,
        CoroutinesDispatchersModule::class,
        AuthenticationMetroViewModelBindings::class,
    ]
)
@Suppress("TooManyFunctions")
interface WireApplicationGraph : ViewModelGraph {
    val wireWorkerFactory: WireWorkerFactory
    val authenticationViewModelGraph: AppAuthenticationViewModelGraph

    @get:KaliumCoreLogic
    val coreLogic: CoreLogic
    val networkUtil: NetworkUtil
    val dispatcherProvider: DispatcherProvider

    fun inject(application: WireApplication)
    fun inject(activity: WireActivity)
    fun inject(activity: AppLockActivity)
    fun inject(activity: OnlineEditorActivity)
    fun inject(activity: CallActivity)
    fun inject(activity: OngoingCallActivity)
    fun inject(service: PersistentWebSocketService)
    fun inject(service: PendingMessagesForegroundService)
    fun inject(service: OfflineDownloadService)
    fun inject(service: CallService)
    fun inject(service: PlayingAudioMessageService)
    fun inject(receiver: StartServiceReceiver)
    fun inject(receiver: IncomingCallActionReceiver)
    fun inject(receiver: EndOngoingCallReceiver)
    fun inject(receiver: MeetingReminderReceiver)
    fun inject(receiver: StopAudioMessageReceiver)
    fun inject(receiver: NotificationReplyReceiver)
    fun inject(receiver: PlayPauseAudioMessageReceiver)
    fun inject(receiver: DriveUploadActionReceiver)

    @DependencyGraph.Factory
    interface Factory {
        fun create(
            @Provides @ApplicationContext context: Context,
            @Provides kaliumConfigs: KaliumConfigs,
            @Provides @KaliumCoreLogic coreLogic: CoreLogic,
            @Includes globalScope: GlobalKaliumScope,
            @Includes sessions: SessionScope,
        ): WireApplicationGraph
    }
}

fun createWireApplicationGraph(context: Context): WireApplicationGraph {
    val applicationContext = context.applicationContext
    val kaliumConfigs = createKaliumConfigs()
    val coreLogic = createCoreLogic(applicationContext, kaliumConfigs)
    val globalScope = coreLogic.getGlobalScope()
    return createGraphFactory<WireApplicationGraph.Factory>().create(
        context = applicationContext,
        kaliumConfigs = kaliumConfigs,
        coreLogic = coreLogic,
        globalScope = globalScope,
        sessions = globalScope.session,
    )
}

val Context.wireApplicationGraph: WireApplicationGraph
    get() = (applicationContext as WireApplication).appGraph
