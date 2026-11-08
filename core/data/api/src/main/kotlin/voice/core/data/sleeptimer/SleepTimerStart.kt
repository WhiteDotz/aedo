package voice.core.data.sleeptimer

import kotlinx.serialization.Serializable

/**
 * Where the book was when a sleep timer was armed.
 *
 * The tail of a timer must not move the saved position, so the morning question can offer a place that is neither
 * "where I am now" (deep in the tail) nor "the first page" (the whole book): the spot the listener actually chose
 * to fall asleep at.
 */
@Serializable
public data class SleepTimerStart(
  val bookId: String,
  val chapterId: String,
  val positionMs: Long,
  val atEpochMillis: Long,
)
