package voice.features.listeningStats

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ListeningStatsFormatTest {

  private fun context(language: String): Context {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration)
  }

  @Test
  fun `selected period always puts the period label before the duration`() {
    val ms = 3_600_000L + 4 * 60_000L

    selectedPeriodLabel(context("en"), "March 2024", ms) shouldBe "March 2024 • 1 h 4 min"
    selectedPeriodLabel(context("es"), "Marzo 2024", ms) shouldBe "Marzo 2024 • 1 h 4 min"
  }
}
