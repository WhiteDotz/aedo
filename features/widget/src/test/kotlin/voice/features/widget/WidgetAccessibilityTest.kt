package voice.features.widget

import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class WidgetAccessibilityTest {

  private fun context(language: String): Context {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(language))
    return base.createConfigurationContext(configuration)
  }

  @Test
  fun `play pause description and skip label follow state and locale`() {
    val en = context("en")
    widgetPlayPauseDescription(en, playing = true) shouldBe "Pause"
    widgetPlayPauseDescription(en, playing = false) shouldBe "Play"
    widgetSkipLabel(en, 30) shouldBe "30s"

    val es = context("es")
    widgetPlayPauseDescription(es, playing = true) shouldBe "Pausar"
    widgetPlayPauseDescription(es, playing = false) shouldBe "Reproducir"
    widgetSkipLabel(es, 30) shouldBe "30s"
  }

  @Test
  fun `skip controls have a clickable container of at least 48 dp`() {
    val ctx = context("en")
    val view = LayoutInflater.from(ctx).inflate(R.layout.widget_compact, null)
    val minPx = (48f * ctx.resources.displayMetrics.density).toInt()

    val rewind = view.findViewById<View>(R.id.rewindContainer)
    val forward = view.findViewById<View>(R.id.fastForwardContainer)
    val rewindIcon = view.findViewById<View>(R.id.rewind)
    val forwardIcon = view.findViewById<View>(R.id.fastForward)

    assertTrue(rewind.minimumWidth >= minPx)
    assertTrue(rewind.minimumHeight >= minPx)
    assertTrue(forward.minimumWidth >= minPx)
    assertTrue(forward.minimumHeight >= minPx)
    rewind.contentDescription shouldNotBe null
    forward.contentDescription shouldNotBe null
    // The icon is decorative; the live description belongs to the clickable container.
    assertNull(rewindIcon.contentDescription)
    assertNull(forwardIcon.contentDescription)
  }
}
