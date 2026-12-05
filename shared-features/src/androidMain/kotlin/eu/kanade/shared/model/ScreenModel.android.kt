package eu.kanade.shared.model

import kotlinx.coroutines.CoroutineScope
import cafe.adriel.voyager.core.model.screenModelScope as voyagerScope

actual typealias ScreenModel = cafe.adriel.voyager.core.model.ScreenModel

actual typealias StateScreenModel<S> = cafe.adriel.voyager.core.model.StateScreenModel<S>

actual val ScreenModel.screenModelScope: CoroutineScope
    get() = voyagerScope
