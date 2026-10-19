package voice.core.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import voice.core.common.rootGraphAs
import voice.core.data.ThemeMode

/** The dark scheme with pure black backgrounds for OLED screens: accents stay, every surface tone goes (nearly) black. */
fun ColorScheme.black(): ColorScheme = copy(
  background = Color.Black,
  surface = Color.Black,
  surfaceDim = Color.Black,
  surfaceContainerLowest = Color.Black,
  surfaceContainerLow = Color(0xFF0A0A0A),
  surfaceContainer = Color(0xFF111111),
  surfaceContainerHigh = Color(0xFF181818),
  surfaceContainerHighest = Color(0xFF202020),
  surfaceBright = Color(0xFF202020),
  surfaceVariant = Color(0xFF181818),
)

/** The AppCompat night mode that makes dialogs and system bars follow the theme. */
fun ThemeMode.nightMode(): Int = when (this) {
  ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
  ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
  ThemeMode.DARK, ThemeMode.BLACK -> AppCompatDelegate.MODE_NIGHT_YES
}

@Composable
fun currentThemeMode(): ThemeMode {
  val themeModeFlow = remember { rootGraphAs<SharedGraph>().themeModeStore.data }
  return themeModeFlow.collectAsState(initial = ThemeMode.SYSTEM, context = Dispatchers.Unconfined).value
}
