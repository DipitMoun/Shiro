package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/** Large screen layout: centered dialogs instead of bottom sheets, wider grids. */
@Composable
@ReadOnlyComposable
expect fun isTabletUi(): Boolean
