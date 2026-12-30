package voice.features.bookOverview.views

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import voice.core.strings.R as StringsR

@RunWith(AndroidJUnit4::class)
class MiniPlayerAccessibilityTest {

  private fun resources(language: String): Resources {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration).resources
  }

  @Test
  fun `seek state describes position and total in the active locale`() {
    miniSeekStateDescription(resources("en"), fraction = 0.5f, durationMs = 300_000L) shouldBe "2:30 of 5:00"
    miniSeekStateDescription(resources("es"), fraction = 0.5f, durationMs = 300_000L) shouldBe "2:30 de 5:00"
  }

  @Test
  fun `book card remaining time is a localized duration instead of a bare clock`() {
    resources("en").getString(StringsR.string.book_time_remaining, "1 h 4 min") shouldBe "1 h 4 min left"
    resources("es").getString(StringsR.string.book_time_remaining, "1 h 4 min") shouldBe "Queda 1 h 4 min"
  }

  @Test
  fun `seek state falls back to a clamped percentage without duration`() {
    miniSeekStateDescription(resources("en"), fraction = 0.5f, durationMs = 0L) shouldBe "50%"
    miniSeekStateDescription(resources("en"), fraction = 1.5f, durationMs = 0L) shouldBe "100%"
    miniSeekStateDescription(resources("en"), fraction = -0.2f, durationMs = 0L) shouldBe "0%"
  }
}
