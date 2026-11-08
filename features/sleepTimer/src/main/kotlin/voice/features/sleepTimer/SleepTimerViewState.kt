package voice.features.sleepTimer

data class SleepTimerViewState(
  val customSleepTime: Int,
  val chapterCount: Int = 1,
  /** Minutes left on the running timer; null when it is off. */
  val activeMinutes: Int? = null,
)
