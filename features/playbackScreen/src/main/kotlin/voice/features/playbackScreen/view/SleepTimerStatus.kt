package voice.features.playbackScreen.view

import android.content.res.Resources
import voice.features.playbackScreen.BookPlayViewState
import kotlin.time.Duration
import voice.core.strings.R as StringsR

internal fun sleepTimerStateDescription(
  resources: Resources,
  state: BookPlayViewState.SleepTimerViewState,
): String = when (state) {
  BookPlayViewState.SleepTimerViewState.Disabled -> resources.getString(StringsR.string.sleep_timer_state_off)
  is BookPlayViewState.SleepTimerViewState.Enabled.WithDuration -> {
    val minutes = sleepTimerRemainingMinutes(state.leftDuration)
    resources.getQuantityString(StringsR.plurals.sleep_timer_state_minutes, minutes, minutes)
  }
  is BookPlayViewState.SleepTimerViewState.Enabled.WithEndOfChapter -> {
    val chapters = state.chaptersRemaining
    resources.getQuantityString(StringsR.plurals.sleep_timer_state_chapters, chapters, chapters)
  }
}

internal fun sleepTimerRemainingMinutes(duration: Duration): Int {
  val ms = duration.inWholeMilliseconds
  if (ms <= 0L) return 0
  return ((ms + 59_999L) / 60_000L).toInt()
}
