package voice.features.sleepTimer

sealed interface SleepTimerViewState {

  /** Timer is off: offer the quick-start chips, chapter picker, and custom duration picker. */
  data class Off(
    val customSleepTime: Int,
    val chapterCount: Int = 1,
  ) : SleepTimerViewState

  /** Timer is running: offer only extend and cancel actions. */
  sealed interface Running : SleepTimerViewState {
    data class WithDuration(
      val remainingMinutes: Int,
    ) : Running

    data class WithEndOfChapter(
      val chaptersRemaining: Int,
    ) : Running
  }
}

sealed interface SleepTimerSheetContent {
  data class Off(
    val quickStartMinutes: List<Int>,
    val chapterCount: Int,
    val customSleepTime: Int,
  ) : SleepTimerSheetContent

  data class RunningTimed(
    val remainingMinutes: Int,
    val extendMinutes: List<Int>,
  ) : SleepTimerSheetContent

  data class RunningChapters(
    val chaptersRemaining: Int,
  ) : SleepTimerSheetContent
}

fun SleepTimerViewState.toSheetContent(): SleepTimerSheetContent = when (this) {
  is SleepTimerViewState.Off -> SleepTimerSheetContent.Off(
    quickStartMinutes = listOf(5, 10, 15),
    chapterCount = chapterCount,
    customSleepTime = customSleepTime,
  )
  is SleepTimerViewState.Running.WithDuration -> SleepTimerSheetContent.RunningTimed(
    remainingMinutes = remainingMinutes,
    extendMinutes = listOf(5, 15),
  )
  is SleepTimerViewState.Running.WithEndOfChapter -> SleepTimerSheetContent.RunningChapters(
    chaptersRemaining = chaptersRemaining,
  )
}
