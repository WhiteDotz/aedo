package voice.features.sleepTimer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.Test

class SleepTimerSheetContentTest {

  @Test
  fun `off state offers quick-start chips, chapter picker, and custom duration`() {
    val content = SleepTimerViewState.Off(customSleepTime = 20, chapterCount = 2).toSheetContent()

    val off = content.shouldBeInstanceOf<SleepTimerSheetContent.Off>()
    off.quickStartMinutes shouldBe listOf(5, 10, 15)
    off.chapterCount shouldBe 2
    off.customSleepTime shouldBe 20
  }

  @Test
  fun `running timed state offers only extend chips without custom default or start chips`() {
    val content = SleepTimerViewState.Running.WithDuration(remainingMinutes = 12).toSheetContent()

    val running = content.shouldBeInstanceOf<SleepTimerSheetContent.RunningTimed>()
    running.remainingMinutes shouldBe 12
    running.extendMinutes shouldBe listOf(5, 15)
  }

  @Test
  fun `running end-of-chapter state offers chapter extension and cancel without start chips`() {
    val content = SleepTimerViewState.Running.WithEndOfChapter(chaptersRemaining = 3).toSheetContent()

    val running = content.shouldBeInstanceOf<SleepTimerSheetContent.RunningChapters>()
    running.chaptersRemaining shouldBe 3
  }
}
