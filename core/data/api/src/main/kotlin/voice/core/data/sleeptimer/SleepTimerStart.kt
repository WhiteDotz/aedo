package voice.core.data.sleeptimer

import kotlinx.serialization.Serializable

/**
 * Where the book was when a sleep timer was armed.
 *
 * Invariants for chained sleep timers:
 * - **Start ([SleepTimerStart]):** recorded only when the listener explicitly arms a new timed
 *   sleep timer (`onAcceptSleepTime`). Extending an already-running timer (from the sheet, or via
 *   a wake shake/knock) does NOT create a new start.
 * - **Chain ([SleepTimerChain]):** the chronological list of starts belonging to the same night
 *   for a single book. Arming again after a previous timer finished or was cancelled appends a
 *   second start so the next-morning dialog can let the listener choose which one to return to.
 *   Multiple starts within the same wall-clock minute collapse to the latest one so the UI never
 *   lists duplicate entries for the same minute.
 * - **Reset / closure:** the chain resets when a timer is armed for a different book or after at
 *   least [SleepTimerChain.DEFAULT_RESET_GAP_MS] (4 hours) since the previous start, and closes
 *   (clears to [SleepTimerChain.EMPTY]) when the morning resume prompt is consumed or a new day
 *   starts.
 */
@Serializable
public data class SleepTimerStart(
  val bookId: String,
  val chapterId: String,
  val positionMs: Long,
  val atEpochMillis: Long,
  val armedMinutes: Int = 0,
)

@Serializable
public data class SleepTimerChain(val entries: List<SleepTimerStart> = emptyList()) {

  public fun recordStart(
    start: SleepTimerStart,
    resetGapMillis: Long = DEFAULT_RESET_GAP_MS,
  ): SleepTimerChain {
    val active = entries.lastOrNull()
    val sameNight = active != null &&
      active.bookId == start.bookId &&
      (start.atEpochMillis - active.atEpochMillis) in 0L until resetGapMillis
    if (!sameNight) {
      return SleepTimerChain(listOf(start))
    }
    val sameMinute = (active.atEpochMillis / MINUTE_MS) == (start.atEpochMillis / MINUTE_MS)
    val next = if (sameMinute) {
      entries.dropLast(1) + start
    } else {
      entries + start
    }
    return SleepTimerChain(next)
  }

  public fun isStaleAt(
    nowEpochMillis: Long,
    resetGapMillis: Long = DEFAULT_RESET_GAP_MS,
  ): Boolean {
    val last = entries.lastOrNull() ?: return false
    return (nowEpochMillis - last.atEpochMillis) >= resetGapMillis
  }

  /** Chronological starts for [bookId], collapsing any same-minute duplicates to the latest entry. */
  public fun forBook(bookId: String): List<SleepTimerStart> {
    val matching = entries.filter { it.bookId == bookId }
    if (matching.size <= 1) return matching
    val deduped = LinkedHashMap<Long, SleepTimerStart>()
    for (entry in matching) {
      deduped[entry.atEpochMillis / MINUTE_MS] = entry
    }
    return deduped.values.toList()
  }

  public companion object {
    public val EMPTY: SleepTimerChain = SleepTimerChain()
    public const val MINUTE_MS: Long = 60_000L

    /** Four hours separates one night's sleep-timer chain from the next day. */
    public const val DEFAULT_RESET_GAP_MS: Long = 4L * 60L * 60L * 1000L
  }
}
