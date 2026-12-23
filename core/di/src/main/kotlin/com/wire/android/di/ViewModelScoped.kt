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
package com.wire.android.di

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.sebaslogen.resaca.KeyInScopeResolver
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import kotlin.reflect.KClass
import kotlin.reflect.cast
import kotlin.time.Duration
import com.sebaslogen.resaca.metro.metroViewModelScoped as resacaMetroViewModelScoped

@Composable
@Suppress("BOUNDS_NOT_ALLOWED_IF_BOUNDED_BY_TYPE_PARAMETER")
inline fun <reified T, reified S, reified R : ScopedArgs, reified FactoryType> wireManualMetroViewModelScoped(
    arguments: R,
    previewProvider: PreviewProvider = EmptyPreviewProvider,
    clearDelay: Duration? = null,
    noinline create: FactoryType.(R) -> T,
): S where T : ViewModel, T : S, FactoryType : ManualViewModelAssistedFactory = previewProvider.findPreviewOr {
    resacaMetroViewModelScoped<T>(
        key = arguments.key,
        clearDelay = clearDelay,
        factory = manualScopedViewModelFactory<T, FactoryType> {
            create(arguments)
        },
        creationExtras = defaultViewModelCreationExtras(),
    ) as S
}

@Composable
@Suppress("BOUNDS_NOT_ALLOWED_IF_BOUNDED_BY_TYPE_PARAMETER")
inline fun <reified T, reified S, reified R : ScopedArgs, reified FactoryType> wireManualMetroViewModelScoped(
    arguments: R,
    noinline keyInScopeResolver: KeyInScopeResolver<String>,
    previewProvider: PreviewProvider = EmptyPreviewProvider,
    clearDelay: Duration? = null,
    noinline create: FactoryType.(R) -> T,
): S where T : ViewModel, T : S, FactoryType : ManualViewModelAssistedFactory = previewProvider.findPreviewOr {
    val argumentsKey = arguments.key
    resacaMetroViewModelScoped<T, String>(
        key = argumentsKey,
        keyInScopeResolver = { keyInScopeResolver(argumentsKey) },
        clearDelay = clearDelay,
        factory = manualScopedViewModelFactory<T, FactoryType> {
            create(arguments)
        },
        creationExtras = defaultViewModelCreationExtras(),
    ) as S
}

@Composable
@PublishedApi
internal inline fun <reified T, reified FactoryType> manualScopedViewModelFactory(
    crossinline create: FactoryType.(CreationExtras) -> T,
): ViewModelProvider.Factory where T : ViewModel, FactoryType : ManualViewModelAssistedFactory {
    val metroViewModelFactory = LocalMetroViewModelFactory.current
    return object : ViewModelProvider.Factory {
        override fun <VM : ViewModel> create(modelClass: KClass<VM>, extras: CreationExtras): VM {
            val factory = metroViewModelFactory.createManuallyAssistedFactory(FactoryType::class)()
            return modelClass.cast(factory.create(extras))
        }
    }
}

@Composable
@PublishedApi
internal fun defaultViewModelCreationExtras(): CreationExtras {
    val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
    }
    return if (viewModelStoreOwner is HasDefaultViewModelProviderFactory) {
        viewModelStoreOwner.defaultViewModelCreationExtras
    } else {
        CreationExtras.Empty
    }
}

@Composable
@PublishedApi
internal inline fun <reified S> PreviewProvider.findPreviewOr(provideViewModel: @Composable () -> S): S {
    val errorMessage = "No preview found for ${S::class.qualifiedName} in preview provider ${this::class.qualifiedName}." +
            " Make sure to add @ViewModelScopedPreview to the ViewModel interface."
    val preview = previews.firstNotNullOfOrNull { it as? S }
    return when {
        LocalInspectionMode.current -> preview ?: error(errorMessage)
        espresso -> preview ?: provideViewModel()
        else -> provideViewModel()
    }
}

// Looked up once: outside of tests the lookup always fails with an exception, too costly to repeat on every recomposition.
val espresso: Boolean by lazy {
    try {
        Class.forName("androidx.test.espresso.Espresso")
        true
    } catch (e: ClassNotFoundException) {
        false
    }
}

/**
 * Interface for arguments for scoped ViewModels.
 * It is used to provide a unique key for the scoped ViewModel.
 */
interface ScopedArgs {
    val key: String
}

@Stable
interface PreviewProvider {
    val previews: List<Any> get() = emptyList()

    companion object {
        fun of(vararg previews: Any) = object : PreviewProvider {
            override val previews: List<Any> = previews.toList()
        }
    }
}
object EmptyPreviewProvider : PreviewProvider

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.SOURCE)
annotation class ViewModelScopedPreview
