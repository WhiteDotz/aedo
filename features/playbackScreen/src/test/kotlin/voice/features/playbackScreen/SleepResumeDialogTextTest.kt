package voice.features.playbackScreen

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.string.shouldContain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import voice.core.strings.R as StringsR

@RunWith(RobolectricTestRunner::class)
class SleepResumeDialogTextTest {

  @Test
  fun `start option label includes the chapter name and position`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val label = context.getString(
      StringsR.string.sleep_resume_start_item,
      "3:00",
      "Chapter Two",
      "1:30",
      30,
    )

    label shouldContain "Chapter Two"
    label shouldContain "1:30"
    label shouldContain "30 min"
  }

  @Test
  fun `dialog message distinguishes stopped time from last counted spot`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val message = context.getString(
      StringsR.string.sleep_resume_message,
      "1:10",
      "Chapter Two",
      "1:05",
    )

    message shouldContain "1:10"
    message shouldContain "Chapter Two"
    message shouldContain "1:05"
  }
}
