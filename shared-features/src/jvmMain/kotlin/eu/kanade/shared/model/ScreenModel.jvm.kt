package eu.kanade.shared.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import java.util.WeakHashMap

actual interface ScreenModel {
    actual fun onDispose() {}
}

actual abstract class StateScreenModel<S> actual constructor(initialState: S) : ScreenModel {
    protected actual val mutableState: MutableStateFlow<S> = MutableStateFlow(initialState)
    actual val state: StateFlow<S> = mutableState.asStateFlow()
}

private val scopes: MutableMap<ScreenModel, CoroutineScope> = Collections.synchronizedMap(WeakHashMap())

actual val ScreenModel.screenModelScope: CoroutineScope
    get() = scopes.getOrPut(this) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

/** Cancels the model's scope and calls [ScreenModel.onDispose]; the desktop calls it when leaving. */
fun ScreenModel.dispose() {
    scopes.remove(this)?.cancel()
    onDispose()
}
