package voice.core.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import voice.core.data.ThemeMode
import voice.core.data.resolvesToDark

@Composable
fun VoiceTheme(content: @Composable () -> Unit) {
  val mode = currentThemeMode()
  val dark = mode.resolvesToDark(isSystemInDarkTheme())
  val colorScheme = if (dark) {
    val base = if (Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(LocalContext.current) else darkColorScheme()
    // black OLED keeps the system accent and only turns the backgrounds black
    if (mode == ThemeMode.BLACK) base.black() else base
  } else {
    if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(LocalContext.current) else lightColorScheme()
  }
  MaterialTheme(colorScheme = colorScheme) {
    content()
  }
}
