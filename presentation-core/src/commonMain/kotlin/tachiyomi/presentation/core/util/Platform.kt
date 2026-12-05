package tachiyomi.presentation.core.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Scrollbar fade duration, ViewConfiguration.getScrollBarFadeDuration() on Android. */
internal expect val scrollBarFadeDurationMillis: Int

/** Delay before the scrollbar fades, ViewConfiguration.getScrollDefaultDelay() on Android. */
internal expect val scrollDefaultDelayMillis: Int

/** Scrollbar thickness in pixels, ViewConfiguration.scaledScrollBarSize on Android. */
@Composable
internal expect fun scrollBarThicknessPx(): Float

@Composable
internal expect fun isLandscape(): Boolean

/** System back (Android back gesture, Escape on desktop). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Calls [onPressedChange] with true while a pointer is down on the element, false otherwise. */
internal expect fun Modifier.onPressedChange(onPressedChange: (Boolean) -> Unit): Modifier

/** Keeps system edge gestures (Android gesture navigation) away from the element. */
internal expect fun Modifier.excludeSystemGestures(): Modifier

/** Whether the on-screen keyboard is shown (WindowInsets.isImeVisible on Android). */
@Composable
internal expect fun isSoftKeyboardVisible(): Boolean
