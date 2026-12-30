package voice.features.sleepTimer

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import voice.core.strings.R as StringsR

@RunWith(AndroidJUnit4::class)
class SleepTimerStringsTest {

  private fun resources(language: String): Resources {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration).resources
  }

  @Test
  fun `spanish singular end-of-chapter means the current chapter, not chapter number one`() {
    val es = resources("es")

    es.getQuantityString(StringsR.plurals.end_of_chapter_count, 1, 1) shouldBe "Fin de 1 capítulo"
    es.getQuantityString(StringsR.plurals.end_of_chapter_count, 3, 3) shouldBe "Fin de 3 capítulos"
  }

  @Test
  fun `english singular end-of-chapter means the current chapter`() {
    val en = resources("en")

    en.getQuantityString(StringsR.plurals.end_of_chapter_count, 1, 1) shouldBe "End of 1 chapter"
    en.getQuantityString(StringsR.plurals.end_of_chapter_count, 3, 3) shouldBe "End of 3 chapters"
  }

  @Test
  fun `chapter and minute step buttons have distinct labels in both locales`() {
    val en = resources("en")
    val enChaptersDecrement = en.getString(StringsR.string.sleep_timer_chapters_decrement)
    val enMinutesDecrement = en.getString(StringsR.string.sleep_timer_minutes_decrement)
    val enChaptersIncrement = en.getString(StringsR.string.sleep_timer_chapters_increment)
    val enMinutesIncrement = en.getString(StringsR.string.sleep_timer_minutes_increment)
    enChaptersDecrement shouldNotBe enMinutesDecrement
    enChaptersIncrement shouldNotBe enMinutesIncrement

    val es = resources("es")
    es.getString(StringsR.string.sleep_timer_chapters_decrement) shouldBe "Reducir los capítulos"
    es.getString(StringsR.string.sleep_timer_minutes_decrement) shouldBe "Reducir los minutos"
    es.getString(StringsR.string.sleep_timer_chapters_increment) shouldBe "Aumentar los capítulos"
    es.getString(StringsR.string.sleep_timer_minutes_increment) shouldBe "Aumentar los minutos"
  }
}
