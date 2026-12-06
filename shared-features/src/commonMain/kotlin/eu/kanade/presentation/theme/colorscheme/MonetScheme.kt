package eu.kanade.presentation.theme.colorscheme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/** Wallpaper colors (Android 12+); null where the platform has none (desktop). */
@Composable
@ReadOnlyComposable
internal expect fun monetColorScheme(): BaseColorScheme?
