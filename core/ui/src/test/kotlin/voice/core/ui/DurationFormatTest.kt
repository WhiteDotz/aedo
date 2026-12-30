package voice.core.ui

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class DurationFormatTest {

  private fun localizedContext(language: String): Context {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration)
  }

  @Test
  fun `hours and minutes use localized unit strings instead of a bare clock`() {
    val ms = 3_600_000L + 4 * 60_000L + 5_000L

    formatDuration(localizedContext("en"), ms) shouldBe "1 h 4 min"
    formatDuration(localizedContext("es"), ms) shouldBe "1 h 4 min"
  }

  @Test
  fun `minutes and seconds and bare seconds keep their units`() {
    formatDuration(localizedContext("en"), 2 * 60_000L + 5_000L) shouldBe "2 min 5 s"
    formatDuration(localizedContext("en"), 7_000L) shouldBe "7 s"
    formatDuration(localizedContext("es"), 7_000L) shouldBe "7 s"
  }

  @Test
  fun `zero duration is spoken as zero minutes`() {
    formatDuration(localizedContext("en"), 0L) shouldBe "0 min"
    formatDuration(localizedContext("es"), 0L) shouldBe "0 min"
  }
}
