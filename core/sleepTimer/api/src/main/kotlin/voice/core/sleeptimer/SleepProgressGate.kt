package voice.core.sleeptimer

import kotlinx.coroutines.flow.StateFlow

/**
 * Whether the progress of what is playing right now may be saved.
 *
 * The tail of a sleep timer runs while the listener is most likely asleep, so [PositionUpdater]
 * must stop moving the saved position once it begins. The gate lives in this module (and not in the
 * timer) because the playback module already depends on it, while the timer depends on playback —
 * the other direction would close the cycle.
 */
public interface SleepProgressGate {

  public val state: StateFlow<State>

  /** Opens the tail of a timer. Each call starts a new run, identified by [State.runId]. */
  public fun stopCounting()

  /**
   * Restores a tail that was already open before a process death, keeping its original run id so
   * the existing [voice.core.data.sleeptimer.SleepStop] floor is preserved instead of overwritten.
   */
  public fun restoreStopped(runId: Long) {
    stopCounting()
  }

  /** Closes the tail: the next saved position is real again. */
  public fun resumeCounting()

  public data class State(
    val counting: Boolean,
    /**
     * Changes every time a tail begins. The playback side writes at most one floor per run, so a
     * timer that is reset and re-armed does not overwrite the previous night's answer.
     */
    val runId: Long,
  )
}
