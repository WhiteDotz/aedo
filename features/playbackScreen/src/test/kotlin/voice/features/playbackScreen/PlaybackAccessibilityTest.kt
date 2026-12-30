package voice.features.playbackScreen

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.playback.misc.Decibel
import voice.features.playbackScreen.view.skipIconScaleX
import voice.features.playbackScreen.view.sleepTimerRemainingMinutes
import voice.features.playbackScreen.view.sleepTimerStateDescription
import voice.features.playbackScreen.view.sliderRowStateDescription
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import voice.core.strings.R as StringsR

@RunWith(AndroidJUnit4::class)
class PlaybackAccessibilityTest {

  private fun resources(language: String): Resources {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration).resources
  }

  @Test
  fun `rewind points left and forward points right in LTR and RTL`() {
    skipIconScaleX(forward = false, layoutDirection = LayoutDirection.Ltr) shouldBe 1f
    skipIconScaleX(forward = true, layoutDirection = LayoutDirection.Ltr) shouldBe -1f
    skipIconScaleX(forward = false, layoutDirection = LayoutDirection.Rtl) shouldBe -1f
    skipIconScaleX(forward = true, layoutDirection = LayoutDirection.Rtl) shouldBe 1f
  }

  @Test
  fun `speed and gain values are localized`() {
    formatSpeedValue(1.25f, Locale.US) shouldBe "1.25"
    formatSpeedValue(1.25f, Locale.forLanguageTag("es-ES")) shouldBe "1,25"

    val gain = VolumeGainFormatter()
    gain.format(Decibel(3f), Locale.US) shouldBe "3.0 dB"
    gain.format(Decibel(3f), Locale.forLanguageTag("es-ES")) shouldBe "3,0 dB"
  }

  @Test
  fun `timeline state describes position, total and both marks`() {
    val en = resources("en")
    val es = resources("es")

    sliderRowStateDescription(
      resources = en,
      positionMs = 150_000,
      durationMs = 300_000,
      listenedMs = 60_000,
      timerMs = 240_000,
    ) shouldBe "2:30 of 5:00. Saved position at 1:00; Sleep timer stopped at 4:00"

    sliderRowStateDescription(
      resources = es,
      positionMs = 150_000,
      durationMs = 300_000,
      listenedMs = null,
      timerMs = 240_000,
    ) shouldBe "2:30 de 5:00. Temporizador detenido en 4:00"
  }

  @Test
  fun `sleep timer state always says off or what is left`() {
    val en = resources("en")
    val es = resources("es")

    sleepTimerStateDescription(en, BookPlayViewState.SleepTimerViewState.Disabled) shouldBe "Off"
    sleepTimerStateDescription(es, BookPlayViewState.SleepTimerViewState.Disabled) shouldBe "Desactivado"

    sleepTimerStateDescription(
      en,
      BookPlayViewState.SleepTimerViewState.Enabled.WithDuration(12.minutes),
    ) shouldBe "12 minutes left"
    sleepTimerStateDescription(
      es,
      BookPlayViewState.SleepTimerViewState.Enabled.WithDuration(12.minutes),
    ) shouldBe "Quedan 12 minutos"

    sleepTimerStateDescription(
      en,
      BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter(1),
    ) shouldBe "end of 1 chapter"
    sleepTimerStateDescription(
      es,
      BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter(1),
    ) shouldBe "fin de 1 capítulo"
    sleepTimerStateDescription(
      en,
      BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter(3),
    ) shouldBe "end of 3 chapters"
    es.getString(StringsR.string.sleep_timer_badge, "Quedan 12 minutos") shouldBe "Temporizador: Quedan 12 minutos"
  }

  @Test
  fun `remaining minutes round up so the last partial minute is not zero`() {
    sleepTimerRemainingMinutes(0.milliseconds) shouldBe 0
    sleepTimerRemainingMinutes(1.milliseconds) shouldBe 1
    sleepTimerRemainingMinutes(60_000.milliseconds) shouldBe 1
    sleepTimerRemainingMinutes(60_001.milliseconds) shouldBe 2
    sleepTimerRemainingMinutes(12.minutes) shouldBe 12
  }
}
