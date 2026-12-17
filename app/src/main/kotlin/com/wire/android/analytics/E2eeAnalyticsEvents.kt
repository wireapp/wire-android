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
package com.wire.android.analytics

import com.wire.android.feature.analytics.model.E2eeAnalyticsEvent
import com.wire.kalium.logic.data.analytics.MetricEvent

internal fun MetricEvent.toAnalyticsEvent(): E2eeAnalyticsEvent = when (this) {
    is MetricEvent.MlsDecryptionFailed -> E2eeAnalyticsEvent("e2ee.mls.decryption_failed", cause)
    is MetricEvent.ProteusDecryptionFailed -> E2eeAnalyticsEvent("e2ee.proteus.decryption_failed_proteus", cause)
    MetricEvent.MlsRejoinedStaleGroup -> E2eeAnalyticsEvent("e2ee.mls.rejoined_stale_group")
    is MetricEvent.MlsResetGroup -> E2eeAnalyticsEvent("e2ee.mls.reset_group", cause)
    MetricEvent.ProteusResetSession -> E2eeAnalyticsEvent("e2ee.proteus.reset_session")
}
