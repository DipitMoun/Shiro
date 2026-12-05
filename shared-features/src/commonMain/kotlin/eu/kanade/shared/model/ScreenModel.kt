package eu.kanade.shared.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Screen state holders of the shared screens. On Android these are Voyager's own types, so the
 * app keeps using rememberScreenModel; the desktop app has a small implementation of its own.
 */
expect interface ScreenModel {
    open fun onDispose()
}

expect abstract class StateScreenModel<S>(initialState: S) : ScreenModel {
    protected val mutableState: MutableStateFlow<S>
    val state: StateFlow<S>
}

/** Scope cancelled when the model is disposed. */
expect val ScreenModel.screenModelScope: CoroutineScope
