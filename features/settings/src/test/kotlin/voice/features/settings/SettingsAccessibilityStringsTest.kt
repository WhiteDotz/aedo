package voice.features.settings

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
class SettingsAccessibilityStringsTest {

  private fun resources(language: String): Resources {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration).resources
  }

  @Test
  fun `slider state values are localized with their units`() {
    val en = resources("en")
    val es = resources("es")

    en.getString(StringsR.string.pref_sleep_knock_threshold_value, 7, 10) shouldBe "Level 7 of 10"
    es.getString(StringsR.string.pref_sleep_knock_threshold_value, 7, 10) shouldBe "Nivel 7 de 10"

    en.getString(StringsR.string.pref_sleep_tail_percent, 80, 20) shouldBe "Counts first 80% · last 20% uncounted"
    es.getString(StringsR.string.pref_sleep_tail_percent, 80, 20) shouldBe "Cuenta el primer 80 % · el último 20 % no cuenta"

    en.getQuantityString(StringsR.plurals.pref_sleep_tail_minutes, 5, 5) shouldBe "The last 5 minutes do not count"
    es.getQuantityString(StringsR.plurals.pref_sleep_tail_minutes, 5, 5) shouldBe "Los últimos 5 minutos no cuentan"

    en.getQuantityString(StringsR.plurals.seconds, 30, 30) shouldBe "30 seconds"
    es.getQuantityString(StringsR.plurals.seconds, 30, 30) shouldBe "30 segundos"
  }

  @Test
  fun `widget config slider labels are localized`() {
    resources("en").getString(StringsR.string.widget_config_opacity_label) shouldBe "Background opacity"
    resources("es").getString(StringsR.string.widget_config_opacity_label) shouldBe "Opacidad del fondo"
    resources("en").getString(StringsR.string.widget_config_text_size_label) shouldBe "Text size"
    resources("es").getString(StringsR.string.widget_config_text_size_label) shouldBe "Tamaño del texto"
  }
}
