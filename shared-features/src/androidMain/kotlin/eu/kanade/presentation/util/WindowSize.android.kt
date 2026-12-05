package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration

// Same threshold as Configuration.isTabletUi() in the app.
@Composable
@ReadOnlyComposable
actual fun isTabletUi(): Boolean = LocalConfiguration.current.smallestScreenWidthDp >= 720
