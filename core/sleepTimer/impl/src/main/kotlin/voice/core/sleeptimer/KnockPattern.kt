package voice.core.sleeptimer

import voice.core.data.sleeptimer.SleepTimerPreference

/**
 * Decides when a stream of per-frame loudness values forms a knock pattern. Pure on purpose: no
 * microphone here, so the re-arm of the cycle (first knock, second knock, third knock...) is a
 * unit test and not a night of trial and error.
 *
 * The noise floor adapts so a fan or a neighbour's TV does not count, and only quiet frames teach
 * it, so a run of knocks cannot raise the bar that is supposed to catch them.
 */
internal class KnockPattern(
  /** The bar a frame must clear to count as a knock, in RMS; comes from the user's threshold setting. */
  private val minKnockLevel: Double = DEFAULT_MIN_KNOCK_LEVEL,
) {

  private var noiseFloor = INITIAL_NOISE_FLOOR
  private var knockCount = 0
  private var firstKnockAtMs = 0L
  private var lastKnockAtMs = 0L

  /**
   * @param elapsedMs time since this listening cycle began; the caller owns the clock.
   * @param level loudness of the frame.
   * @return true when this frame completes the 2–3 knock cluster.
   */
  fun onFrame(
    elapsedMs: Long,
    level: Double,
  ): Boolean {
    val threshold = maxOf(noiseFloor * NOISE_RATIO, minKnockLevel)
    if (level < threshold) {
      noiseFloor = noiseFloor * (1 - NOISE_ADAPTATION) + level * NOISE_ADAPTATION
      if (knockCount > 0 && elapsedMs - lastKnockAtMs > CLUSTER_GAP_MS) knockCount = 0
      return false
    }
    if (elapsedMs - lastKnockAtMs < MIN_KNOCK_GAP_MS) return false
    if (knockCount == 0 || elapsedMs - firstKnockAtMs > CLUSTER_GAP_MS) {
      knockCount = 1
      firstKnockAtMs = elapsedMs
    } else {
      knockCount++
    }
    lastKnockAtMs = elapsedMs
    return knockCount >= KNOCKS_TO_WAKE
  }

  companion object {
    /**
     * The fallback bar, and the only definition of "default": derived from the default level the
     * settings slider starts at. A literal here used to sit next to its own number in the scale and
     * drift (900 next to a level-3 bar of 933) — the setting, the slider and the detector must
     * never quote two different defaults.
     */
    val DEFAULT_MIN_KNOCK_LEVEL: Double =
      SleepTimerPreference.knockThresholdRms(SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL)
    const val INITIAL_NOISE_FLOOR = 120.0
    const val NOISE_RATIO = 5.0
    const val NOISE_ADAPTATION = 0.02
    const val MIN_KNOCK_GAP_MS = 120L
    const val CLUSTER_GAP_MS = 1_500L
    const val KNOCKS_TO_WAKE = 2
  }
}
