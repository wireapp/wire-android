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
package com.wire.android.ui.home.conversations.media.preview

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wire.android.datastore.GlobalDataStore
import com.wire.android.ui.home.conversations.usecase.HandleUriAssetUseCase
import com.wire.android.ui.sharing.ImportedMediaAsset
import com.wire.android.util.ImageQuality
import com.wire.android.util.dispatchers.DispatcherProvider
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wire.android.di.metro.WireAssistedViewModelBinding
import com.wire.android.ui.home.conversations.ConversationCoreManualViewModelFactoryGroup

@WireAssistedViewModelBinding(ConversationCoreManualViewModelFactoryGroup::class)
class ImagesPreviewViewModel @AssistedInject constructor(
    @Assisted private val navigationArgs: ImagesPreviewNavArgs,
    private val handleUriAsset: HandleUriAssetUseCase,
    private val dispatchers: DispatcherProvider,
    private val globalDataStore: GlobalDataStore,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(navigationArgs: ImagesPreviewNavArgs): ImagesPreviewViewModel
    }

    var viewState by mutableStateOf(
        ImagesPreviewState(
            conversationId = navigationArgs.conversationId,
            conversationName = navigationArgs.conversationName
        )
    )
        private set

    // Original uris by asset key, needed to import the images again when the quality changes.
    private val sourceUris = mutableMapOf<String, Uri>()

    init {
        viewModelScope.launch {
            val quality = if (globalDataStore.sendImagesInOriginalQualityFlow().first()) ImageQuality.ORIGINAL else ImageQuality.REDUCED
            viewState = viewState.copy(imageQuality = quality, isQualitySelectorEnabled = globalDataStore.askImageQualityFlow().first())
            importAssets(navigationArgs.assetUriList, quality)
        }
    }

    fun onSelected(index: Int) {
        viewState = viewState.copy(selectedIndex = index)
    }

    fun onRemove(index: Int) {
        viewState = viewState.copy(assetBundleList = viewState.assetBundleList.removeAt(index))
    }

    fun onImageQualityChanged(quality: ImageQuality) {
        if (quality == viewState.imageQuality || viewState.isLoading || viewState.isChangingQuality) return
        viewState = viewState.copy(imageQuality = quality, isChangingQuality = true)
        val uris = viewState.assetBundleList.mapNotNull { sourceUris[it.assetBundle.key] }
        viewModelScope.launch { reimportAssets(uris, quality) }
    }

    // Keeps the current images and selected page on screen while re-importing, to avoid flickering.
    private suspend fun reimportAssets(uris: List<Uri>, quality: ImageQuality) {
        val imported = uris.map { uri -> uri to handleImportedAsset(uri, quality) }
        sourceUris.clear()
        imported.forEach { (uri, asset) -> asset?.let { sourceUris[it.assetBundle.key] = uri } }
        val assets = imported.mapNotNull { it.second }.toPersistentList()
        viewState = viewState.copy(
            assetBundleList = assets,
            selectedIndex = viewState.selectedIndex.coerceIn(0, (assets.size - 1).coerceAtLeast(0)),
            isChangingQuality = false
        )
    }

    private suspend fun importAssets(uris: List<Uri>, quality: ImageQuality) {
        viewState = viewState.copy(isLoading = true)
        sourceUris.clear()
        val assets = uris.map { uri -> handleImportedAsset(uri, quality)?.also { sourceUris[it.assetBundle.key] = uri } }
        viewState = viewState.copy(
            assetBundleList = assets.filterNotNull().toPersistentList(),
            selectedIndex = 0,
            isLoading = false
        )
    }

    private suspend fun handleImportedAsset(uri: Uri, quality: ImageQuality): ImportedMediaAsset? = withContext(dispatchers.io()) {
        when (val result = handleUriAsset.invoke(uri, saveToDeviceIfInvalid = false, imageQuality = quality)) {
            is HandleUriAssetUseCase.Result.Failure.AssetTooLarge -> ImportedMediaAsset(result.assetBundle, result.maxLimitInMB)

            HandleUriAssetUseCase.Result.Failure.Unknown -> null
            is HandleUriAssetUseCase.Result.Success -> ImportedMediaAsset(result.assetBundle, null)
        }
    }
}
