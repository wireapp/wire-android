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
package com.wire.android.feature.analytics

import android.app.Application
import android.content.Context
import android.os.Build
import com.wire.android.appLogger
import com.wire.android.feature.analytics.model.AnalyticsEvent
import com.wire.android.feature.analytics.model.AnalyticsEventConstants
import com.wire.android.feature.analytics.model.AnalyticsEventConstants.APP_NAME
import com.wire.android.feature.analytics.model.AnalyticsEventConstants.APP_VERSION
import com.wire.android.feature.analytics.model.AnalyticsEventConstants.DEVICE_MODEL
import com.wire.android.feature.analytics.model.AnalyticsEventConstants.OS_VERSION
import com.wire.android.feature.analytics.model.AnalyticsProfileProperties
import com.wire.android.feature.analytics.model.AnalyticsSettings
import ly.count.android.sdk.Countly
import ly.count.android.sdk.CountlyConfig
import ly.count.android.sdk.DeviceIdType

class AnonymousAnalyticsRecorderImpl(
    private val appVersion: String,
    private val appName: String,
    private val instanceName: String
) : AnonymousAnalyticsRecorder {

    private val countly: Countly?
        get() = Countly.getInstance(instanceName)

    override fun configure(
        context: Context,
        analyticsSettings: AnalyticsSettings
    ) = wrapCountlyRequest {
        if (isAnalyticsInitialized()) return@wrapCountlyRequest

        val countlyConfig = CountlyConfig(
            context,
            analyticsSettings.countlyAppKey,
            analyticsSettings.countlyServerUrl
        ).apply {
            setApplication(context.applicationContext as Application)
            enableTemporaryDeviceIdMode() // Nothing is sent until a proper ID is placed
            enableManualSessionControl()
            enableManualSessionControlHybridMode()
            setLoggingEnabled(analyticsSettings.enableDebugLogging)
        }

        val instance = Countly.instance(instanceName)
        instance.init(countlyConfig)

        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val globalSegmentations = mapOf<String, String>(
            APP_NAME to AnalyticsEventConstants.APP_NAME_ANDROID,
            APP_VERSION to packageInfo.versionName.orEmpty()
        )
        instance.views()?.setGlobalViewSegmentation(globalSegmentations)
    }

    override fun beginSession() = wrapCountlyRequest {
        countly?.sessions()?.beginSession()
    }

    override fun endSession() = wrapCountlyRequest {
        countly?.sessions()?.endSession()
    }

    override fun sendEvent(event: AnalyticsEvent) = wrapCountlyRequest {
        val instance = countly ?: return@wrapCountlyRequest
        val segmentation = event.toSegmentation().toMutableMap().apply {
            put(APP_VERSION, appVersion)
            put(APP_NAME, appName)
            put(DEVICE_MODEL, Build.MODEL)
            put(OS_VERSION, Build.VERSION.RELEASE)
        }
        instance.events()?.recordEvent(event.key, segmentation)
        if (event is AnalyticsEvent.RegistrationPersonalAccount) {
            // Registration tracking can stop as soon as the account is created.
            instance.requestQueue()?.flushQueues()
        }
    }

    override fun halt() = wrapCountlyRequest {
        val instance = countly ?: return@wrapCountlyRequest
        instance.halt()
        Countly.removeInstance(instanceName)
    }

    override fun stop() = wrapCountlyRequest {
        if (countly != null) Countly.removeInstance(instanceName)
    }

    override fun setTrackingIdentifier(identifier: String, merge: Boolean): TrackingIdentifierUpdate {
        var update = TrackingIdentifierUpdate.Failed
        wrapCountlyRequest {
            val deviceId = countly?.deviceId() ?: return@wrapCountlyRequest
            val shouldMerge = merge && deviceId.type == DeviceIdType.DEVELOPER_SUPPLIED && deviceId.getID() != identifier
            if (shouldMerge) {
                deviceId.changeWithMerge(identifier)
            } else if (deviceId.getID() != identifier) {
                deviceId.changeWithoutMerge(identifier)
            }
            if (deviceId.getID() == identifier) {
                update = if (shouldMerge) TrackingIdentifierUpdate.Merged else TrackingIdentifierUpdate.Applied
            }
        }
        return update
    }

    override fun setProfileProperties(profileProperties: AnalyticsProfileProperties) = wrapCountlyRequest {
        countly?.userProfile()?.apply {
            setProperty(AnalyticsEventConstants.TEAM_IS_TEAM, profileProperties.isTeamMember)
            profileProperties.teamId?.let {
                setProperty(AnalyticsEventConstants.TEAM_TEAM_ID, it)
            }
            profileProperties.teamMembersAmount?.let {
                setProperty(AnalyticsEventConstants.TEAM_TEAM_SIZE, it)
            }
            profileProperties.isEnterprise?.let {
                setProperty(AnalyticsEventConstants.TEAM_IS_ENTERPRISE, it)
            }
            profileProperties.contactsAmount?.let {
                setProperty(AnalyticsEventConstants.USER_CONTACTS, it)
            }
        }
        countly?.userProfile()?.save()
    }

    override fun isAnalyticsInitialized(): Boolean = countly?.isInitialized == true

    override fun recordView(screen: String) = wrapCountlyRequest {
        countly?.views()?.startAutoStoppedView(screen)
    }

    override fun stopView(screen: String) = wrapCountlyRequest {
        countly?.views()?.stopViewWithName(screen)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun wrapCountlyRequest(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // Countly SDK throws exceptions on some cases, just log it
            // We don't want to crash the app because of that.
            appLogger.e("$TAG: Countly SDK request failed: ${e::class.simpleName}")
        }
    }

    companion object {
        private const val TAG = "AnonymousAnalyticsRecorderImpl"
    }
}
