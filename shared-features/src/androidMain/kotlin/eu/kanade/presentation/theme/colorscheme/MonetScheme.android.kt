package eu.kanade.presentation.theme.colorscheme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

@Composable
@ReadOnlyComposable
internal actual fun monetColorScheme(): BaseColorScheme? = MonetColorScheme(LocalContext.current)
