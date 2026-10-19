package voice.core.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.Test
import voice.core.data.ThemeMode

class BlackColorSchemeTest {

  @Test
  fun `black keeps the base accents and darkens every surface tone`() {
    val base = darkColorScheme(primary = Color(0xFF80CBC4))

    val black = base.black()

    black.primary shouldBe base.primary
    black.background shouldBe Color.Black
    black.surface shouldBe Color.Black
    black.surfaceContainerLowest shouldBe Color.Black
    // the elevated layers stay distinguishable over black, but nearly black
    listOf(black.surfaceContainerLow, black.surfaceContainer, black.surfaceContainerHigh, black.surfaceContainerHighest)
      .zipWithNext { lower, higher -> higher.luminance() > lower.luminance() }
      .all { it } shouldBe true
    black.surfaceContainerHighest.luminance() shouldBeLessThan 0.05f
    black.onBackground shouldBe base.onBackground
  }

  @Test
  fun `night mode follows the theme mode`() {
    ThemeMode.SYSTEM.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    ThemeMode.LIGHT.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_NO
    ThemeMode.DARK.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_YES
    ThemeMode.BLACK.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_YES
  }
}
