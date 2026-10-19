package voice.core.data

import io.kotest.matchers.shouldBe
import org.junit.Test

class ThemeModeTest {

  @Test
  fun `SYSTEM follows the system, LIGHT and DARK do not`() {
    ThemeMode.SYSTEM.resolvesToDark(systemDark = true) shouldBe true
    ThemeMode.SYSTEM.resolvesToDark(systemDark = false) shouldBe false
    ThemeMode.LIGHT.resolvesToDark(systemDark = true) shouldBe false
    ThemeMode.DARK.resolvesToDark(systemDark = false) shouldBe true
    ThemeMode.BLACK.resolvesToDark(systemDark = false) shouldBe true
  }
}
