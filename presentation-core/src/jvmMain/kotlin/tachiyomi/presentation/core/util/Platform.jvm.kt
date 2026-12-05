package tachiyomi.presentation.core.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

// Android framework defaults (ViewConfiguration): 250 ms fade, 300 ms delay, 4 dp bar.
internal actual val scrollBarFadeDurationMillis: Int = 250

internal actual val scrollDefaultDelayMillis: Int = 300

@Composable
internal actual fun scrollBarThicknessPx(): Float = with(LocalDensity.current) { 4.dp.toPx() }

// Desktop windows are laid out like a landscape tablet.
@Composable
internal actual fun isLandscape(): Boolean = true

// No system back on desktop yet: sheets close with their own controls. Escape gets wired to
// this when the shared screens arrive in the desktop app.
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

internal actual fun Modifier.onPressedChange(onPressedChange: (Boolean) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                when (event.type) {
                    PointerEventType.Press -> onPressedChange(true)
                    PointerEventType.Release, PointerEventType.Exit -> onPressedChange(false)
                }
            }
        }
    }

// No edge gestures on desktop.
internal actual fun Modifier.excludeSystemGestures(): Modifier = this

// Physical keyboard: there is no on-screen keyboard to watch.
@Composable
internal actual fun isSoftKeyboardVisible(): Boolean = false
