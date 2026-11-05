package voice.core.data.sleeptimer

import kotlinx.serialization.Serializable

/**
 * Where the countdown stopped counting progress during the last sleep-timer run.
 *
 * The tail of a sleep timer plays while the listener is probably asleep, so the position it reaches
 * is not trustworthy as "where I am". [floorPositionMs] is the last place the listener was still
 * awake and [stoppedPositionMs] where the audio finally stopped; the next day the playback screen
 * offers to go back to the floor, keep everything, or restart the book.
 */
@Serializable
public data class SleepStop(
  /** Identifies one sleep-timer run; two timers in a night overwrite each other by design. */
  val runId: Long,
  val bookId: String,
  val chapterId: String,
  /** Last position that still counted as listened. */
  val floorPositionMs: Long,
  /** Where playback actually stopped, deep in the tail. Null until the tail reports a position. */
  val stoppedPositionMs: Long? = null,
  val stoppedChapterId: String? = null,
  /** Wall clock when the tail began — roughly when the listener fell asleep. */
  val atEpochMillis: Long,
)
