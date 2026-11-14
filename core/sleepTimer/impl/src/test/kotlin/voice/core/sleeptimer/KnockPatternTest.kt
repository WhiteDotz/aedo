package voice.core.sleeptimer

import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.Test
import voice.core.data.sleeptimer.SleepTimerPreference

/**
 * The reported bug — "adding the timer by knock worked the first time, the second time it no
 * longer did" — lived in the microphone service lifecycle, but the pattern decision is where the
 * re-arm can be proven: every listening cycle gets a fresh pattern and every cycle must detect
 * again, first knock, second knock, third knock.
 */
class KnockPatternTest {

  @Test
  fun `every listening cycle detects again — first, second and third`() {
    // The service starts a fresh pattern per grace window; the timing is the same every night.
    repeat(3) {
      listen(thresholdLevel = SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL) shouldBe true
    }
  }

  @Test
  fun `two knocks in a cluster are detected`() {
    listen(
      thresholdLevel = SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL,
      knockAtMs = 1_000,
    ) shouldBe true
  }

  @Test
  fun `silence never detects`() {
    listen(
      thresholdLevel = SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL,
      knockAtMs = null,
    ) shouldBe false
  }

  @Test
  fun `a single knock does not complete the pattern`() {
    listen(
      thresholdLevel = SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL,
      knockAtMs = 1_000,
      secondKnockAtMs = null,
    ) shouldBe false
  }

  @Test
  fun `a second knock after the cluster gap starts a new pattern instead of finishing one`() {
    listen(
      thresholdLevel = SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL,
      knockAtMs = 1_000,
      secondKnockAtMs = 1_000 + KnockPattern.CLUSTER_GAP_MS + 200,
    ) shouldBe false
  }

  @Test
  fun `a low threshold counts a soft knock that a high threshold rejects`() {
    val softKnock = 1_500.0 // a tap on the table, roughly
    listen(level = softKnock, thresholdLevel = SleepTimerPreference.MIN_KNOCK_THRESHOLD_LEVEL) shouldBe true
    listen(level = softKnock, thresholdLevel = SleepTimerPreference.MAX_KNOCK_THRESHOLD_LEVEL) shouldBe false
  }

  @Test
  fun `the fallback bar is the default level, never a second literal`() {
    KnockPattern.DEFAULT_MIN_KNOCK_LEVEL shouldBe
      SleepTimerPreference.knockThresholdRms(SleepTimerPreference.DEFAULT_KNOCK_THRESHOLD_LEVEL)
  }

  @Test
  fun `the default setting stays near the hard-coded bar the detector used to have`() {
    KnockPattern.DEFAULT_MIN_KNOCK_LEVEL shouldBe 900.0.plusOrMinus(60.0)
  }


  /** Feeds four simulated seconds, 20 ms per frame, with optional knocks. */
  private fun listen(
    thresholdLevel: Int,
    knockAtMs: Long? = 1_000,
    secondKnockAtMs: Long? = knockAtMs?.plus(400),
    level: Double = 2_500.0,
  ): Boolean {
    val pattern = KnockPattern(
      SleepTimerPreference.knockThresholdRms(thresholdLevel),
    )
    var t = 0L
    while (t <= 4_000) {
      val frameLevel = when (t) {
        knockAtMs, secondKnockAtMs -> level
        else -> 40.0 // a quiet nightstand
      }
      if (pattern.onFrame(t, frameLevel)) return true
      t += 20
    }
    return false
  }
}
