package voice.core.data

import kotlinx.serialization.Serializable

/** How the app is themed: following the system, forced light or dark, or dark with pure black backgrounds for OLED screens. */
@Serializable
public enum class ThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
  BLACK,
}

/** Whether the app renders dark under this mode, given what the system asks for. */
public fun ThemeMode.resolvesToDark(systemDark: Boolean): Boolean = when (this) {
  ThemeMode.SYSTEM -> systemDark
  ThemeMode.LIGHT -> false
  ThemeMode.DARK, ThemeMode.BLACK -> true
}
