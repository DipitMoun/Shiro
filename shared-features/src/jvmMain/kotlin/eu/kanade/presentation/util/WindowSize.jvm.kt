package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

// A desktop window is a large screen.
@Composable
@ReadOnlyComposable
actual fun isTabletUi(): Boolean = true
