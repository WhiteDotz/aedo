package voice.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import voice.core.data.resolvesToDark

@Composable
fun isDarkTheme(): Boolean = currentThemeMode().resolvesToDark(isSystemInDarkTheme())
