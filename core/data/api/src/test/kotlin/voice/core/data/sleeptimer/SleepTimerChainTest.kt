package voice.core.data.sleeptimer

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.Instant

class SleepTimerChainTest {

  private val nightStart = Instant.parse("2026-12-07T23:00:10Z").toEpochMilli()

  private fun start(
    bookId: String = "book1",
    chapterId: String = "ch1",
    positionMs: Long = 10_000L,
    atEpochMillis: Long = nightStart,
    armedMinutes: Int = 30,
  ): SleepTimerStart = SleepTimerStart(
    bookId = bookId,
    chapterId = chapterId,
    positionMs = positionMs,
    atEpochMillis = atEpochMillis,
    armedMinutes = armedMinutes,
  )

  @Test
  fun `recording a single start produces a one-item chain`() {
    val first = start(armedMinutes = 30)

    val chain = SleepTimerChain.EMPTY.recordStart(first)

    chain.forBook("book1") shouldContainExactly listOf(first)
  }

  @Test
  fun `arming a second timer on the same night appends to the chain`() {
    val first = start(positionMs = 1_000L, atEpochMillis = nightStart, armedMinutes = 30)
    val second = start(positionMs = 15_000L, atEpochMillis = nightStart + 35 * 60_000L, armedMinutes = 20)

    val chain = SleepTimerChain.EMPTY
      .recordStart(first)
      .recordStart(second)

    chain.forBook("book1") shouldContainExactly listOf(first, second)
  }

  @Test
  fun `arming twice within the same wall-clock minute deduplicates to the latest entry`() {
    val first = start(positionMs = 1_000L, atEpochMillis = nightStart, armedMinutes = 30)
    val sameMinute = start(positionMs = 2_000L, atEpochMillis = nightStart + 25_000L, armedMinutes = 20)

    val chain = SleepTimerChain.EMPTY
      .recordStart(first)
      .recordStart(sameMinute)

    chain.forBook("book1") shouldContainExactly listOf(sameMinute)
  }

  @Test
  fun `forBook collapses pre-existing same-minute duplicates`() {
    val first = start(positionMs = 1_000L, atEpochMillis = nightStart, armedMinutes = 30)
    val dup = start(positionMs = 2_000L, atEpochMillis = nightStart + 10_000L, armedMinutes = 15)
    val later = start(positionMs = 9_000L, atEpochMillis = nightStart + 20 * 60_000L, armedMinutes = 20)

    SleepTimerChain(listOf(first, dup, later)).forBook("book1") shouldContainExactly listOf(dup, later)
  }

  @Test
  fun `a new day gap or a different book resets the chain`() {
    val first = start(bookId = "book1", atEpochMillis = nightStart)
    val nextDay = start(bookId = "book1", atEpochMillis = nightStart + SleepTimerChain.DEFAULT_RESET_GAP_MS)
    val otherBook = start(bookId = "book2", atEpochMillis = nextDay.atEpochMillis + 5 * 60_000L)

    val afterDay = SleepTimerChain.EMPTY.recordStart(first).recordStart(nextDay)
    afterDay.forBook("book1") shouldContainExactly listOf(nextDay)
    afterDay.isStaleAt(nextDay.atEpochMillis + SleepTimerChain.DEFAULT_RESET_GAP_MS) shouldBe true
    afterDay.isStaleAt(nextDay.atEpochMillis + 60_000L) shouldBe false

    val afterBookSwitch = afterDay.recordStart(otherBook)
    afterBookSwitch.forBook("book1").shouldBeEmpty()
    afterBookSwitch.forBook("book2") shouldContainExactly listOf(otherBook)
  }
}
