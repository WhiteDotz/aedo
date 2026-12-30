package voice.core.scanner

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.common.DispatcherProvider

@RunWith(AndroidJUnit4::class)
class ScanCoalescingTest {

  @Test
  fun `requests during an active scan coalesce into one follow-up`() = runTest {
    val gate = CompletableDeferred<Unit>()
    var scans = 0
    val scanner = mockk<MediaScanner> {
      coEvery { scan(any(), any()) } coAnswers {
        scans += 1
        if (scans == 1) gate.await()
      }
    }
    val trigger = newTrigger(scanner)

    trigger.scan()
    runCurrent()
    scans shouldBe 1

    trigger.scanCoalesced()
    trigger.scanCoalesced()
    trigger.scanCoalesced()
    runCurrent()
    scans shouldBe 1

    gate.complete(Unit)
    advanceUntilIdle()
    scans shouldBe 2
  }

  @Test
  fun `a coalesced request starts scanning immediately when idle`() = runTest {
    var scans = 0
    val scanner = mockk<MediaScanner> {
      coEvery { scan(any(), any()) } coAnswers { scans += 1 }
    }
    val trigger = newTrigger(scanner)

    trigger.scanCoalesced()
    advanceUntilIdle()
    scans shouldBe 1

    trigger.scanCoalesced()
    advanceUntilIdle()
    scans shouldBe 2
  }

  private fun TestScope.newTrigger(scanner: MediaScanner): MediaScanTrigger {
    return MediaScanTrigger(
      audiobookFolders = FakeManagedFolders(),
      scanner = scanner,
      coverScanner = mockk(relaxed = true),
      bookRepo = mockk { coEvery { all() } returns emptyList() },
      documentFileFactory = mockk(relaxed = true),
      dispatcherProvider = DispatcherProvider(coroutineContext, coroutineContext, coroutineContext),
    )
  }
}
