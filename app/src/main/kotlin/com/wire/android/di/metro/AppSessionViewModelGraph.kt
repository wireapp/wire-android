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

import com.wire.android.di.CurrentAccount
import com.wire.android.di.ImageLoadingModule
import com.wire.android.di.accountScoped.BackupModule
import com.wire.android.di.accountScoped.CellsModule
import com.wire.android.di.accountScoped.PagingModule
import com.wire.android.di.accountScoped.SessionModule
import com.wire.android.feature.cells.ui.CellsMetroViewModelBindings
import com.wire.android.feature.meetings.ui.MeetingsManualViewModelFactoryMetroBindings
import com.wire.android.feature.meetings.ui.MeetingsMetroViewModelBindings
import com.wire.android.feature.sketch.SketchMetroViewModelBindings
import com.wire.android.pdfviewer.PdfViewerManualViewModelFactoryMetroBindings
import com.wire.android.search.SearchManualViewModelFactoryMetroBindings
import com.wire.android.ui.authentication.AuthenticationViewModelGraph
import com.wire.android.ui.calling.CallingManualViewModelFactoryMetroBindings
import com.wire.android.ui.calling.CallingMetroViewModelBindings
import com.wire.android.ui.common.CommonManualViewModelFactoryMetroBindings
import com.wire.android.ui.common.CommonMetroViewModelBindings
import com.wire.android.ui.common.CoreUICommonManualViewModelFactoryMetroBindings
import com.wire.android.ui.debug.DebugInfoManualViewModelFactoryMetroBindings
import com.wire.android.ui.debug.DebugInfoViewModelGraph
import com.wire.android.ui.debug.DebugMetroViewModelBindings
import com.wire.android.ui.home.HomeMetroViewModelBindings
import com.wire.android.ui.home.HomeViewModelGraph
import com.wire.android.ui.home.conversations.ConversationCoreManualViewModelFactoryMetroBindings
import com.wire.android.ui.home.conversations.ConversationDetailsManualViewModelFactoryMetroBindings
import com.wire.android.ui.home.conversations.ConversationSearchFolderManualViewModelFactoryMetroBindings
import com.wire.android.ui.home.conversations.ConversationSearchFolderMetroViewModelBindings
import com.wire.android.ui.home.settings.SettingsManualViewModelFactoryMetroBindings
import com.wire.android.util.ui.WireSessionImageLoader
import com.wire.android.videoplayer.VideoPlayerManualViewModelFactoryMetroBindings
import com.wire.android.audioplayer.AudioPlayerManualViewModelFactoryMetroBindings
import com.wire.kalium.cells.CellsScope
import com.wire.kalium.logic.data.user.UserId
import com.wire.kalium.logic.feature.UserSessionScope
import com.wire.kalium.logic.feature.app.AppScope as AppsScope
import com.wire.kalium.logic.feature.backup.legacy.LegacyBackupScope
import com.wire.kalium.logic.feature.backup.legacy.legacyBackup
import com.wire.kalium.logic.feature.call.CallsScope
import com.wire.kalium.logic.feature.channels.ChannelsScope
import com.wire.kalium.logic.feature.client.ClientScope
import com.wire.kalium.logic.feature.connection.ConnectionScope
import com.wire.kalium.logic.feature.conversation.ConversationScope
import com.wire.kalium.logic.feature.debug.DebugScope
import com.wire.kalium.logic.feature.meeting.MeetingScope
import com.wire.kalium.logic.feature.message.MessageScope
import com.wire.kalium.logic.feature.search.SearchScope
import com.wire.kalium.logic.feature.service.ServiceScope
import com.wire.kalium.logic.feature.team.TeamScope
import com.wire.kalium.logic.feature.user.UserScope
import com.wire.kalium.util.DebugKaliumApi
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.GraphExtension
import dev.zacsweers.metro.Includes
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.asContribution
import dev.zacsweers.metrox.viewmodel.ViewModelGraph

@GraphExtension(
    MetroSessionScope::class,
    bindingContainers = [
        SessionModule::class,
        BackupModule::class,
        CellsModule::class,
        PagingModule::class,
        WireMetroViewModelBindings::class,
        DebugInfoManualViewModelFactoryMetroBindings::class,
        DebugMetroViewModelBindings::class,
        HomeMetroViewModelBindings::class,
        ConversationSearchFolderMetroViewModelBindings::class,
        ConversationSearchFolderManualViewModelFactoryMetroBindings::class,
        ConversationCoreManualViewModelFactoryMetroBindings::class,
        ConversationDetailsManualViewModelFactoryMetroBindings::class,
        SettingsManualViewModelFactoryMetroBindings::class,
        CallingManualViewModelFactoryMetroBindings::class,
        CallingMetroViewModelBindings::class,
        CommonManualViewModelFactoryMetroBindings::class,
        CommonMetroViewModelBindings::class,
        CellsMetroViewModelBindings::class,
        MeetingsMetroViewModelBindings::class,
        MeetingsManualViewModelFactoryMetroBindings::class,
        SketchMetroViewModelBindings::class,
        CoreUICommonManualViewModelFactoryMetroBindings::class,
        SearchManualViewModelFactoryMetroBindings::class,
        VideoPlayerManualViewModelFactoryMetroBindings::class,
        AudioPlayerManualViewModelFactoryMetroBindings::class,
        PdfViewerManualViewModelFactoryMetroBindings::class,
        ImageLoadingModule::class,
    ]
)
interface AppSessionViewModelGraph :
    ViewModelGraph,
    AuthenticationViewModelGraph,
    DebugInfoViewModelGraph,
    HomeViewModelGraph {
    @get:CurrentAccount
    val currentAccount: UserId

    val session: UserSessionScope

    override val viewModelScopeKey: String
        get() = currentAccount.toString()

    val wireSessionImageLoader: WireSessionImageLoader

    @ContributesTo(AppScope::class)
    @GraphExtension.Factory
    interface Factory {
        @Suppress("LongParameterList")
        fun createAppSessionViewModelGraph(
            @Provides @CurrentAccount currentAccount: UserId,
            @Includes session: UserSessionScope,
            @Includes apps: AppsScope,
            @Includes calls: CallsScope,
            @Includes cells: CellsScope,
            @Includes channels: ChannelsScope,
            @Includes client: ClientScope,
            @Includes connection: ConnectionScope,
            @Includes conversations: ConversationScope,
            @Includes debug: DebugScope,
            @Includes legacyBackup: LegacyBackupScope,
            @Includes meetings: MeetingScope,
            @Includes messages: MessageScope,
            @Includes search: SearchScope,
            @Includes services: ServiceScope,
            @Includes team: TeamScope,
            @Includes users: UserScope,
        ): AppSessionViewModelGraph
    }
}

/** Opens the account's session once and takes every scope from it. After a new login, the account needs a new graph. */
@OptIn(DebugKaliumApi::class)
fun WireApplicationGraph.createSessionViewModelGraph(currentAccount: UserId): AppSessionViewModelGraph {
    val session = coreLogic.getSessionScope(currentAccount)
    return asContribution<AppSessionViewModelGraph.Factory>().createAppSessionViewModelGraph(
        currentAccount = currentAccount,
        session = session,
        apps = session.apps,
        calls = session.calls,
        cells = session.cells,
        channels = session.channels,
        client = session.client,
        connection = session.connection,
        conversations = session.conversations,
        debug = session.debug,
        legacyBackup = session.legacyBackup,
        meetings = session.meetings,
        messages = session.messages,
        search = session.search,
        services = session.service,
        team = session.team,
        users = session.users,
    )
}
