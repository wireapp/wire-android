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
package com.wire.android.ui.sharing

import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Named

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ShareCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.map
import com.wire.android.BuildConfig
import com.wire.android.appLogger
import com.wire.android.di.ApplicationContext
import com.wire.android.model.ImageAsset
import com.wire.android.model.SnackBarMessage
import com.wire.android.ui.common.textfield.textAsFlow
import com.wire.android.ui.common.DEFAULT_SEARCH_QUERY_DEBOUNCE
import com.wire.android.ui.home.conversations.usecase.GetConversationsFromSearchUseCase
import com.wire.android.ui.home.conversations.usecase.HandleUriAssetUseCase
import com.wire.android.ui.home.conversationslist.model.ConversationItemType
import com.wire.android.ui.home.conversationslist.model.ConversationItem
import com.wire.android.ui.home.messagecomposer.SelfDeletionDuration
import com.wire.android.util.EMPTY
import com.wire.android.util.FILE_PROVIDER_SHARED_FILES_ROOT
import com.wire.android.util.dispatchers.DispatcherProvider
import com.wire.android.util.getProviderAuthority
import com.wire.kalium.common.error.StorageFailure
import com.wire.kalium.logic.data.id.ConversationId
import com.wire.kalium.logic.data.message.SelfDeletionTimer
import com.wire.kalium.logic.data.message.SelfDeletionTimer.Companion.SELF_DELETION_LOG_TAG
import com.wire.kalium.logic.feature.client.IsWireCellsEnabledUseCase
import com.wire.kalium.logic.feature.conversation.ObserveConversationDetailsUseCase
import com.wire.kalium.logic.feature.selfDeletingMessages.ObserveSelfDeletionTimerSettingsForConversationUseCase
import com.wire.kalium.logic.feature.selfDeletingMessages.PersistNewSelfDeletionTimerUseCase
import com.wire.kalium.logic.feature.user.ObserveSelfUserUseCase
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(FlowPreview::class)
@Suppress("LongParameterList", "TooManyFunctions")
class ImportMediaAuthenticatedViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val getSelf: ObserveSelfUserUseCase,
    private val getConversationsPaginated: GetConversationsFromSearchUseCase,
    private val observeConversationDetails: ObserveConversationDetailsUseCase,
    private val handleUriAsset: HandleUriAssetUseCase,
    private val persistNewSelfDeletionTimerUseCase: PersistNewSelfDeletionTimerUseCase,
    private val observeSelfDeletionSettingsForConversation: ObserveSelfDeletionTimerSettingsForConversationUseCase,
    val dispatchers: DispatcherProvider,
    @Named("drivePermissionsEnabled") private val drivePermissionsEnabled: Boolean,
    private val isWireCellsEnabled: IsWireCellsEnabledUseCase,
    @Named("driveOffboardingEnabled") private val driveOffboardingEnabled: Boolean,
) : ViewModel() {
    val searchQueryTextState: TextFieldState = TextFieldState()
    private val conversationsFlow: Flow<PagingData<ConversationItemType>> = searchQueryTextState.textAsFlow()
        .distinctUntilChanged()
        .map { it.toString() }
        .debounce { if (it.isEmpty()) 0L else DEFAULT_SEARCH_QUERY_DEBOUNCE }
        .onStart { emit(String.EMPTY) }
        .flatMapLatest { searchQuery ->
            getConversationsPaginated(
                searchQuery = searchQuery,
                fromArchive = false,
                onlyInteractionEnabled = true,
                newActivitiesOnTop = false,
                useStrictMlsFilter = BuildConfig.USE_STRICT_MLS_FILTER
            ).map {
                it.map {
                    it as ConversationItemType
                }
            }
        }
        .flowOn(dispatchers.io())
    var importMediaState by mutableStateOf(
        ImportMediaAuthenticatedState(
            conversations = conversationsFlow,
            drivePermissionsEnabled = drivePermissionsEnabled,
            // Pessimistic until the team Drive state is resolved, so a drive conversation is never selectable by mistake.
            isDriveOffboarded = driveOffboardingEnabled,
        )
    )
        private set
    var avatarAsset by mutableStateOf<ImageAsset.UserAvatarAsset?>(null)
        private set

    private val _infoMessage = MutableSharedFlow<SnackBarMessage>()
    val infoMessage = _infoMessage.asSharedFlow()
    private var selectedConversationJob: Job? = null

    init {
        viewModelScope.launch {
            loadUserAvatar()
        }
        if (driveOffboardingEnabled) {
            viewModelScope.launch {
                val isOffboarded = !isWireCellsEnabled()
                importMediaState = importMediaState.copy(isDriveOffboarded = isOffboarded)
            }
        }
    }

    fun onRemove(index: Int) {
        importMediaState = importMediaState.copy(importedAssets = importMediaState.importedAssets.removeAt(index))
    }

    private fun loadUserAvatar() = viewModelScope.launch {
        getSelf().collect { selfUser ->
            avatarAsset = selfUser.previewPicture?.let {
                ImageAsset.UserAvatarAsset(it)
            }
        }
    }

    fun onConversationClicked(conversationItem: ConversationItem) {
        if (!importMediaState.isConversationSelectable(conversationItem)) {
            appLogger.i("$TAG: Ignoring selection of a conversation with viewer only access")
            return
        }
        val conversationId = conversationItem.conversationId
        selectedConversationJob?.cancel()
        clearSelection()
        selectedConversationJob = viewModelScope.launch {
            val selfDeletingTimer = observeSelfDeletionSettingsForConversation(
                conversationId = conversationId,
                considerSelfUserSettings = true
            ).first()
            if (selfDeletingTimer !is SelfDeletionTimer.Disabled) {
                val logMap = selfDeletingTimer.toLogString(
                    "User timer update for conversationId=${conversationId.toLogString()} on ImportMediaScreen"
                )
                appLogger.d("$SELF_DELETION_LOG_TAG: $logMap")
            }
            importMediaState = importMediaState.copy(
                selectedConversationItem = listOf(conversationId),
                selfDeletingTimer = selfDeletingTimer
            )
            val missingConversation = observeConversationDetails(conversationId).firstOrNull { it.isMissingConversation() }
            if (missingConversation != null) {
                clearSelection()
            }
        }
    }

    suspend fun isSelectedConversationAvailable(conversationId: ConversationId): Boolean {
        if (importMediaState.selectedConversationItem.firstOrNull() != conversationId) return false

        val selectionJob = selectedConversationJob
        val result = observeConversationDetails(conversationId).firstOrNull()
        val isStillSelected = selectedConversationJob == selectionJob &&
            importMediaState.selectedConversationItem.firstOrNull() == conversationId

        if (isStillSelected && result?.isMissingConversation() == true) {
            clearSelection()
        }
        return isStillSelected && result is ObserveConversationDetailsUseCase.Result.Success
    }

    private fun ObserveConversationDetailsUseCase.Result.isMissingConversation(): Boolean =
        this is ObserveConversationDetailsUseCase.Result.Failure && storageFailure == StorageFailure.DataNotFound

    private fun clearSelection() {
        importMediaState = importMediaState.copy(
            selectedConversationItem = emptyList(),
            selfDeletingTimer = SelfDeletionTimer.Disabled
        )
    }

    suspend fun handleReceivedDataFromSharingIntent(activity: AppCompatActivity) {
        val incomingIntent = ShareCompat.IntentReader(activity)
        appLogger.i("Received data from sharing intent ${incomingIntent.streamCount}")
        importMediaState = importMediaState.copy(isImporting = true)
        if (incomingIntent.streamCount == 0) {
            handleSharedText(incomingIntent.text.toString())
        } else {
            val providerAuthority = activity.getProviderAuthority()
            val sharedUris = if (incomingIntent.isSingleShare) {
                incomingIntent.stream?.let(::listOf).orEmpty()
            } else {
                activity.intent.sharingUris()
            }
            val hasTrustedWireCaller = activity.hasTrustedWireShareCaller(providerAuthority, sharedUris)
            handleReceivedUrisFromSharingIntent(providerAuthority, hasTrustedWireCaller, sharedUris)
        }
        importMediaState = importMediaState.copy(isImporting = false)
    }

    suspend fun handleReceivedDataFromInternalShare(uris: List<Uri>) {
        appLogger.i("Received data from internal share ${uris.size}")
        importMediaState = importMediaState.copy(isImporting = true)
        val providerAuthority = context.getProviderAuthority()
        val importedMediaAssets = uris.mapNotNull { uri ->
            if (uri.isWireInternalShareUri(providerAuthority)) {
                handleImportedAsset(uri)
            } else {
                appLogger.w("$TAG: Ignoring internal share URI outside Wire's share provider root")
                null
            }
        }
        importMediaState = importMediaState.copy(
            importedAssets = importedMediaAssets.toPersistentList(),
            isImporting = false
        )
        importedMediaAssets.firstOrNull { it.assetSizeExceeded != null }?.let {
            onSnackbarMessage(SendMessagesSnackbarMessages.MaxAssetSizeExceeded(it.assetSizeExceeded!!))
        }
    }

    private fun handleSharedText(text: String) {
        appLogger.d("$TAG: handleSharedText")
        importMediaState = importMediaState.copy(importedText = text)
    }

    internal suspend fun handleReceivedUrisFromSharingIntent(
        providerAuthority: String,
        hasTrustedWireCaller: Boolean,
        uris: List<Uri>
    ) {
        if (uris.shouldRejectSharingIntent(providerAuthority, hasTrustedWireCaller)) {
            appLogger.w("$TAG: Rejecting share intent containing URI from Wire's own file provider")
            return
        }
        val importedMediaAssets = uris.mapNotNull {
            handleImportedAsset(it)
        }

        importMediaState = importMediaState.copy(importedAssets = importedMediaAssets.toPersistentList())

        importedMediaAssets.firstOrNull { it.assetSizeExceeded != null }?.let {
            onSnackbarMessage(SendMessagesSnackbarMessages.MaxAssetSizeExceeded(it.assetSizeExceeded!!))
        }
    }

    fun onNewSelfDeletionTimerPicked(selfDeletionDuration: SelfDeletionDuration) =
        viewModelScope.launch {
            importMediaState.selectedConversationItem.firstOrNull()?.let {
                importMediaState = importMediaState.copy(
                    selfDeletingTimer = SelfDeletionTimer.Enabled(selfDeletionDuration.value)
                )
                val logMap = importMediaState.selfDeletingTimer.toLogString(
                    "user timer update for conversationId=${it.toLogString()} on ImportMediaScreen"
                )
                appLogger.d("$SELF_DELETION_LOG_TAG: $logMap")
                persistNewSelfDeletionTimerUseCase(
                    conversationId = it,
                    newSelfDeletionTimer = importMediaState.selfDeletingTimer
                )
            }
        }

    private suspend fun handleImportedAsset(uri: Uri): ImportedMediaAsset? =
        withContext(dispatchers.io()) {
            when (val result = handleUriAsset.invoke(uri, saveToDeviceIfInvalid = false)) {
                is HandleUriAssetUseCase.Result.Failure.AssetTooLarge -> {
                    appLogger.w("$TAG: Failed to import asset message: Asset too large")
                    ImportedMediaAsset(result.assetBundle, result.maxLimitInMB)
                }

                HandleUriAssetUseCase.Result.Failure.Unknown -> {
                    appLogger.e("$TAG: Failed to import asset message: Unknown error")
                    null
                }

                is HandleUriAssetUseCase.Result.Success -> ImportedMediaAsset(result.assetBundle, null)
            }
        }

    private fun onSnackbarMessage(type: SnackBarMessage) = viewModelScope.launch {
        _infoMessage.emit(type)
    }

    companion object {
        private const val TAG = "[ImportMediaAuthenticatedViewModel]"
    }
}

internal fun Uri.isWireFileProviderUri(providerAuthority: String): Boolean =
    scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) &&
        authority?.substringAfterLast('@') == providerAuthority

internal fun Uri.shouldRejectWireFileProviderShare(providerAuthority: String, hasTrustedWireCaller: Boolean): Boolean =
    isWireFileProviderUri(providerAuthority) && !hasTrustedWireCaller

internal fun List<Uri>.shouldRejectSharingIntent(providerAuthority: String, hasTrustedWireCaller: Boolean): Boolean =
    any { uri -> uri.shouldRejectWireFileProviderShare(providerAuthority, hasTrustedWireCaller) }

internal fun Intent.sharingUris(): List<Uri> =
    when (action) {
        Intent.ACTION_SEND -> (extras?.get(Intent.EXTRA_STREAM) as? Uri)?.let(::listOf) ?: emptyList()
        Intent.ACTION_SEND_MULTIPLE -> {
            @Suppress("UNCHECKED_CAST")
            (extras?.get(Intent.EXTRA_STREAM) as? List<*>)?.filterIsInstance<Uri>() ?: emptyList()
        }
        else -> emptyList()
    }

internal fun Intent.shouldRejectSharingIntent(providerAuthority: String, hasTrustedWireCaller: Boolean): Boolean =
    sharingUris().shouldRejectSharingIntent(providerAuthority, hasTrustedWireCaller)

internal fun Uri.isWireInternalShareUri(providerAuthority: String): Boolean =
    isWireFileProviderUri(providerAuthority) &&
        authority == providerAuthority &&
        pathSegments.let { segments ->
            segments.size > 1 &&
                segments.firstOrNull() == FILE_PROVIDER_SHARED_FILES_ROOT &&
                segments.none { it == ".." }
        }

internal fun List<Uri>.areWireFileProviderUrisReadableBy(
    providerAuthority: String,
    canReadUri: (Uri) -> Boolean
): Boolean =
    filter { it.isWireFileProviderUri(providerAuthority) }
        .takeIf { it.isNotEmpty() }
        ?.all { uri -> runCatching { canReadUri(uri) }.getOrDefault(false) }
        ?: false

internal fun AppCompatActivity.hasTrustedWireShareCaller(
    providerAuthority: String,
    uris: List<Uri>
): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
        uris.areWireFileProviderUrisReadableBy(providerAuthority) { uri ->
            canCallerReadSharedUri(uri)
        }

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun AppCompatActivity.canCallerReadSharedUri(uri: Uri): Boolean =
    runCatching {
        (caller ?: initialCaller).checkContentUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
