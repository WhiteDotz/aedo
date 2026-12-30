package voice.core.data.sleeptimer

import kotlinx.serialization.Serializable

/**
 * An armed sleep timer as it must survive the app process being killed.
 *
 * Android (especially MIUI/HyperOS) may kill the process while a foreground playback service is
 * running; everything kept only in memory is lost. [savedAtEpochMillis] anchors [remainingMillis]
 * to wall clock time, so a restart knows how much time actually elapsed while the process was dead.
 *
 * [counting] is false when the listener paused playback: the remaining time stays frozen until the
 * next resume. [tailStarted] and [tailRunId] keep the "sounds but does not count" invariant across
 * the restart, preserving the existing [SleepStop] floor created when the tail began.
 */
@Serializable
public data class SleepTimerSnapshot(
  /** Duration the current run was armed for; wake extension falls back to this. */
  val armedDurationMillis: Long,
  /** Full duration for auto-reset, including any manual extensions. */
  val fullDurationMillis: Long,
  val remainingMillis: Long,
  val savedAtEpochMillis: Long,
  val counting: Boolean,
  val tailStarted: Boolean = false,
  val tailRunId: Long = 0L,
)
