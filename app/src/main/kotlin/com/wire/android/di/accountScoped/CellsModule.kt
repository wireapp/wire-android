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

import com.wire.android.ui.home.conversations.model.messagetypes.multipart.CellAssetRefreshHelper
import com.wire.android.pdfviewer.PdfPreSignedLoader
import com.wire.android.pdfviewer.PdfRemoteLoader
import com.wire.kalium.cells.domain.usecase.RefreshCellAssetStateUseCase
import com.wire.kalium.cells.domain.usecase.download.DownloadCellFileUseCase
import com.wire.kalium.cells.domain.usecase.download.DownloadCellVersionUseCase
import com.wire.kalium.common.functional.fold
import com.wire.kalium.logic.featureFlags.KaliumConfigs
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import java.io.IOException
import okio.Path.Companion.toOkioPath
import okio.sink

@BindingContainer
class CellsModule {

    @Provides
    fun provideRefreshHelper(refreshAsset: RefreshCellAssetStateUseCase, kaliumConfigs: KaliumConfigs): CellAssetRefreshHelper =
        CellAssetRefreshHelper(
            refreshAsset = refreshAsset,
            featureFlags = kaliumConfigs,
        )

    @Provides
    fun providePdfPreSignedLoader(download: DownloadCellVersionUseCase): PdfPreSignedLoader =
        PdfPreSignedLoader { url, outFile ->
            outFile.sink().use { sink ->
                download(
                    bufferedSink = sink,
                    preSignedUrl = url,
                    onProgressUpdate = { _, _ -> },
                ).fold(
                    { failure -> Result.failure(IOException("PDF rendition download failed: $failure")) },
                    { Result.success(Unit) },
                )
            }
        }

    @Provides
    fun providePdfRemoteLoader(download: DownloadCellFileUseCase): PdfRemoteLoader =
        PdfRemoteLoader { assetId, remotePath, conversationId, assetSize, outFile ->
            download(
                assetId = assetId,
                conversationId = conversationId,
                outFilePath = outFile.toPath().toOkioPath(),
                assetSize = assetSize,
                remoteFilePath = remotePath,
                onProgressUpdate = {},
            ).fold(
                { failure -> Result.failure(IOException("PDF download failed: $failure")) },
                { Result.success(Unit) },
            )
        }
}
