package tachiyomi.presentation.core.util

import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

internal actual val scrollBarFadeDurationMillis: Int
    get() = ViewConfiguration.getScrollBarFadeDuration()

internal actual val scrollDefaultDelayMillis: Int
    get() = ViewConfiguration.getScrollDefaultDelay()

@Composable
internal actual fun scrollBarThicknessPx(): Float {
    val context = LocalContext.current
    return remember { ViewConfiguration.get(context).scaledScrollBarSize.toFloat() }
}

@Composable
internal actual fun isLandscape(): Boolean = LocalConfiguration.current.orientation == ORIENTATION_LANDSCAPE

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled = enabled, onBack = onBack)

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun Modifier.onPressedChange(onPressedChange: (Boolean) -> Unit): Modifier =
    pointerInteropFilter {
        onPressedChange(
            when (it.action) {
                MotionEvent.ACTION_DOWN -> true

                else -> false
            },
        )

        true
    }

internal actual fun Modifier.excludeSystemGestures(): Modifier = systemGestureExclusion()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal actual fun isSoftKeyboardVisible(): Boolean = WindowInsets.isImeVisible
