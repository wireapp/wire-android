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
package com.wire.android.navigation

import com.wire.android.config.DefaultServerConfig
import com.wire.android.di.KaliumCoreLogic
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.configuration.server.ServerConfig
import com.wire.kalium.logic.feature.auth.LoginContext
import kotlinx.coroutines.flow.first
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Named
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.SingleIn

/**
 * Selects the login flow for the default backend or custom server links.
 */
@SingleIn(AppScope::class)
class LoginTypeSelector @Inject constructor(
    @KaliumCoreLogic private val coreLogic: Lazy<CoreLogic>,
    @Named("useNewLoginForDefaultBackend") private val useNewLoginForDefaultBackend: Boolean,
) {

    /**
     * Observe the [LoginContext] for the given [ServerConfig.Links].
     */
    private suspend fun loginContextFlow(serverLinks: ServerConfig.Links) =
        coreLogic.value.getGlobalScope().observeLoginContext(serverLinks)

    /**
     *  Determine if the new login flow can be used for the given [ServerConfig.Links].
     */
    suspend fun canUseNewLogin(serverLinks: ServerConfig.Links?) = when {
        serverLinks == null -> canUseNewLogin()
        // The new flow starts backend discovery before it can collect proxy credentials.
        serverLinks.apiProxy?.needsAuthentication == true -> false
        else -> loginContextFlow(serverLinks).first() == LoginContext.EnterpriseLogin
    }

    /**
     * Determine if the new login flow can be used for the default [ServerConfig.Links] - [DefaultServerConfig].
     */
    fun canUseNewLogin() = useNewLoginForDefaultBackend
}
