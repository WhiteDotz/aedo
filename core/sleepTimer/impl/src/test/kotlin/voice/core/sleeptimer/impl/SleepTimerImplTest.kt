package voice.core.sleeptimer.impl

import androidx.datastore.core.DataStore
import io.kotest.matchers.collections.shouldBeStrictlyDecreasing
import io.kotest.matchers.collections.shouldContainOnly
import io.kotest.matchers.collections.shouldEndWith
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.Runs
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.BeforeClass
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.sleeptimer.SleepTimerSnapshot
import voice.core.data.sleeptimer.SleepZoneMode
import voice.core.logging.api.LogWriter
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.sleeptimer.KnockDetector
import voice.core.sleeptimer.ShakeDetector
import voice.core.sleeptimer.SleepProgressGateImpl
import voice.core.sleeptimer.SleepTimer
import voice.core.sleeptimer.SleepTimerImpl
import voice.core.sleeptimer.SleepTimerMode
import voice.core.sleeptimer.SleepTimerState
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private class TestShakeDetector : ShakeDetector {
  private val shakes = Channel<Unit>(capacity = Channel.UNLIMITED)
  override suspend fun detect() {
    shakes.receive()
  }

  fun shake() {
    shakes.trySend(Unit)
  }
}

private class TestKnockDetector : KnockDetector {
  private val knocks = Channel<Unit>(capacity = Channel.UNLIMITED)

  var prepared = false
  var prepareCount = 0
  var releaseCount = 0

  override fun prepare() {
    prepared = true
    prepareCount++
  }

  override suspend fun detect() {
    knocks.receive()
  }

  override fun release() {
    prepared = false
    releaseCount++
  }

  override fun meter(): Flow<Double> = emptyFlow()

  fun knock() {
    knocks.trySend(Unit)
  }
}

class SleepTimerImplTest {

  private val playStateManager = PlayStateManager().apply {
    playState = PlayStateManager.PlayState.Playing
  }
  private val shakeDetector = TestShakeDetector()
  private val knockDetector = TestKnockDetector()
  private val progressGate = SleepProgressGateImpl()
  private val sleepTimerPreferenceStore = MemoryDataStore(SleepTimerPreference.Default)
  private val setVolumeSlots = mutableListOf<Float>()
  private val playerController = mockk<PlayerController> {
    every { setVolume(capture(setVolumeSlots)) } just Runs
    every { pauseWithRewind(any()) } answers {
      playStateManager.playState = PlayStateManager.PlayState.Paused
    }
    every {
      play()
    } answers {
      playStateManager.playState = PlayStateManager.PlayState.Playing
    }
  }

  private val fadeOutStore = MemoryDataStore(2.seconds)
  private val snapshotStore = MemoryDataStore<SleepTimerSnapshot?>(null)
  private val testDispatcher = StandardTestDispatcher()
  private val testScope = TestScope(testDispatcher)
  private var wallClockMs = 1_800_000_000_000L

  private val sleepTimer: SleepTimer = newTimer()

  private fun newTimer(
    snapshots: DataStore<SleepTimerSnapshot?> = snapshotStore,
    gate: SleepProgressGateImpl = progressGate,
  ): SleepTimerImpl {
    val dispatcherProvider = DispatcherProvider(testDispatcher, testDispatcher, testDispatcher)
    return SleepTimerImpl(
      playStateManager,
      shakeDetector,
      sleepTimerPreferenceStore,
      playerController,
      gate,
      knockDetector,
      fadeOutStore,
      snapshots,
      dispatcherProvider,
    ).also {
      // Drive the monotonic countdown clock from the test scheduler's virtual time.
      it.monotonicNanos = { testDispatcher.scheduler.currentTime * 1_000_000L }
      it.currentTimeMillis = { wallClockMs }
    }
  }

  @Test
  fun `initial state is disabled`() {
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `countdown finishes at the exact duration even when it is not a multiple of the tick`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(1234.milliseconds))

    advanceTimeBy(1300.milliseconds)
    runCurrent()

    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `extending adds exactly the requested time to the real remaining time`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(4200.milliseconds)
    runCurrent()
    // Published state is still the 4.0s tick; the real remaining time is 5.8s.
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithDuration(6.seconds)

    sleepTimer.extend(5.seconds)
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithDuration(10_800.milliseconds)

    advanceTimeBy(10_700.milliseconds)
    runCurrent()
    sleepTimer.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    advanceTimeBy(200.milliseconds)
    runCurrent()
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `auto reset after an extension returns to the extended full duration`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(4200.milliseconds)
    sleepTimer.extend(5.seconds)
    advanceTimeBy(2.seconds)

    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(1.seconds)
    playStateManager.playState = PlayStateManager.PlayState.Playing
    runCurrent()

    val state = sleepTimer.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    ((state.leftDuration > 14.seconds) && (state.leftDuration <= 15.seconds)) shouldBe true
  }

  @Test
  fun `extending out of fade-out releases the prepared knock detector`() = testScope.runTest {
    fadeOutStore.updateData { 2.seconds }
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 1)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(8.seconds)
    runCurrent()
    knockDetector.prepared shouldBe true

    sleepTimer.extend(5.seconds)
    knockDetector.prepared shouldBe false

    // Fade-out starts again for the extended end (remaining hits 2s five seconds later).
    advanceTimeBy(5.seconds)
    runCurrent()
    knockDetector.prepared shouldBe true
  }

  @Test
  fun `repeated extensions do not accumulate extra seconds`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(4200.milliseconds)
    sleepTimer.extend(5.seconds)
    advanceTimeBy(1100.milliseconds)
    sleepTimer.extend(5.seconds)

    // 10s - 4.2s + 5s - 1.1s + 5s = 14.7s left at t=5.3s, so it must end at t=20.0s.
    advanceTimeBy(14_600.milliseconds)
    runCurrent()
    sleepTimer.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    advanceTimeBy(200.milliseconds)
    runCurrent()
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `countdown survives a process restart using wall clock time`() = testScope.runTest {
    val store = MemoryDataStore<SleepTimerSnapshot?>(null)
    store.updateData {
      SleepTimerSnapshot(
        armedDurationMillis = 10_000L,
        fullDurationMillis = 10_000L,
        remainingMillis = 8_000L,
        savedAtEpochMillis = wallClockMs,
        counting = true,
      )
    }
    wallClockMs += 2_000L
    val restored = newTimer(snapshots = store)

    runCurrent()
    val state = restored.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    ((state.leftDuration > 5.seconds) && (state.leftDuration <= 6.seconds)) shouldBe true

    advanceTimeBy(5900.milliseconds)
    runCurrent()
    restored.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    advanceTimeBy(200.milliseconds)
    runCurrent()
    restored.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    runCurrent()
    store.data.first() shouldBe null
  }

  @Test
  fun `restored timer keeps its deadline without auto resetting when playback starts`() = testScope.runTest {
    val store = MemoryDataStore<SleepTimerSnapshot?>(null)
    store.updateData {
      SleepTimerSnapshot(
        armedDurationMillis = 10_000L,
        fullDurationMillis = 10_000L,
        remainingMillis = 8_000L,
        savedAtEpochMillis = wallClockMs,
        counting = true,
      )
    }
    wallClockMs += 2_000L
    playStateManager.playState = PlayStateManager.PlayState.Paused
    val restored = newTimer(snapshots = store)

    runCurrent()
    advanceTimeBy(1.seconds)
    playStateManager.playState = PlayStateManager.PlayState.Playing
    runCurrent()
    advanceTimeBy(4600.milliseconds)
    runCurrent()
    restored.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    advanceTimeBy(500.milliseconds)
    runCurrent()
    restored.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `timer that expired while dead stops the next playback within grace`() = testScope.runTest {
    val store = MemoryDataStore<SleepTimerSnapshot?>(null)
    store.updateData {
      SleepTimerSnapshot(
        armedDurationMillis = 10_000L,
        fullDurationMillis = 10_000L,
        remainingMillis = 8_000L,
        savedAtEpochMillis = wallClockMs,
        counting = true,
      )
    }
    wallClockMs += 8_000L + 60_000L
    playStateManager.playState = PlayStateManager.PlayState.Paused
    val restored = newTimer(snapshots = store)

    runCurrent()
    restored.state.value shouldBe SleepTimerState.Enabled.WithDuration(Duration.ZERO)

    playStateManager.playState = PlayStateManager.PlayState.Playing
    runCurrent()
    restored.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    runCurrent()
    store.data.first() shouldBe null
  }

  @Test
  fun `timer expired longer than grace is discarded instead of pausing next day`() = testScope.runTest {
    val store = MemoryDataStore<SleepTimerSnapshot?>(null)
    store.updateData {
      SleepTimerSnapshot(
        armedDurationMillis = 10_000L,
        fullDurationMillis = 10_000L,
        remainingMillis = 8_000L,
        savedAtEpochMillis = wallClockMs,
        counting = true,
      )
    }
    wallClockMs += 8_000L + 31.minutes.inWholeMilliseconds
    playStateManager.playState = PlayStateManager.PlayState.Paused
    val restored = newTimer(snapshots = store)

    runCurrent()
    restored.state.value shouldBe SleepTimerState.Disabled
    playStateManager.playState = PlayStateManager.PlayState.Playing
    runCurrent()
    restored.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 0) { playerController.pauseWithRewind(any()) }
    runCurrent()
    store.data.first() shouldBe null
  }

  @Test
  fun `a pause during the tail does not reset the countdown or reopen the progress gate`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = true, zoneCountedPercent = 30) }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(7500.milliseconds)
    runCurrent()
    progressGate.state.value.counting shouldBe false

    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(1.seconds)
    playStateManager.playState = PlayStateManager.PlayState.Playing
    runCurrent()

    val state = sleepTimer.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    (state.leftDuration <= 3.seconds) shouldBe true
    progressGate.state.value.counting shouldBe false

    advanceTimeBy(4.seconds)
    runCurrent()
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `restored tail keeps the original progress gate run id`() = testScope.runTest {
    val store = MemoryDataStore<SleepTimerSnapshot?>(null)
    store.updateData {
      SleepTimerSnapshot(
        armedDurationMillis = 10_000L,
        fullDurationMillis = 10_000L,
        remainingMillis = 6_000L,
        savedAtEpochMillis = wallClockMs,
        counting = true,
        tailStarted = true,
        tailRunId = 1L,
      )
    }
    val freshGate = SleepProgressGateImpl()
    val restored = newTimer(snapshots = store, gate = freshGate)

    runCurrent()
    freshGate.state.value.counting shouldBe false
    freshGate.state.value.runId shouldBe 1L
    restored.state.value.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
  }

  @Test
  fun `enable with fixed duration eventually disables and pauses playback`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(1.seconds))

    advanceTimeBy(2.seconds)
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `enable with EndOfChapter sets state`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.EndOfChapter())

    advanceTimeBy(1)
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)
  }

  @Test
  fun `disable cancels timer and resets state`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(5.seconds))
    advanceTimeBy(1.seconds)

    sleepTimer.disable()

    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `reset is no-op when autoResetEnabled is false`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = false) }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(3.seconds)

    val stateBefore = sleepTimer.state.value
    stateBefore.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    sleepTimer.reset()
    advanceTimeBy(1.seconds)

    val stateAfter = sleepTimer.state.value
    stateAfter.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    // countdown continued — remaining time decreased, it was NOT reset to full
    (stateAfter.leftDuration < stateBefore.leftDuration) shouldBe true
  }

  @Test
  fun `reset restarts countdown when autoResetEnabled is true`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = true) }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(3.seconds)

    val stateBefore = sleepTimer.state.value
    stateBefore.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    sleepTimer.reset()
    runCurrent() // drain the reset coroutine so enable() fires before advancing time
    advanceTimeBy(1.seconds)

    val stateAfter = sleepTimer.state.value
    stateAfter.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    // countdown restarted — remaining time is greater than it was before reset
    (stateAfter.leftDuration > stateBefore.leftDuration) shouldBe true
  }

  @Test
  fun withDurationResetsVolume() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(5.seconds))
    advanceTimeBy(3.seconds)
    yield()

    // after the first 3 seconds, the volume should not have been decreased
    setVolumeSlots.shouldContainOnly(1F)

    setVolumeSlots.clear()
    advanceTimeBy(1.seconds)
    yield()
    // now we're in fade-out phase, volume should decrease
    setVolumeSlots.shouldNotBeEmpty()
      .shouldBeStrictlyDecreasing()

    // after the timer finished, volume should be reset
    setVolumeSlots.clear()
    advanceTimeBy(2.seconds)
    yield()
    setVolumeSlots.shouldEndWith(1f)
  }

  @Test
  fun `progress stops counting when the tail begins and comes back after the timer`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData {
      it.copy(zoneMode = SleepZoneMode.PERCENT, zoneCountedPercent = 50, shakeEnabled = false)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))

    advanceTimeBy(3.seconds)
    runCurrent()
    progressGate.state.value.counting shouldBe true

    advanceTimeBy(3.seconds)
    runCurrent()
    // 6 of 10 seconds in: the last half is the tail
    progressGate.state.value.counting shouldBe false

    advanceTimeBy(5.seconds)
    runCurrent()
    // once the night is over the position may be saved again
    progressGate.state.value.counting shouldBe true
  }

  @Test
  fun `a tail of zero keeps every second counted`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData {
      it.copy(zoneMode = SleepZoneMode.PERCENT, zoneCountedPercent = 100, shakeEnabled = false)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(30.seconds))

    advanceTimeBy(20.seconds)
    runCurrent()
    progressGate.state.value.counting shouldBe true
  }

  @Test
  fun shake_does_not_cancel_second_countdown_after_window() = testScope.runTest {
    val longDuration = 4.minutes
    // no explicit extension configured: a wake signal buys the same stretch that was armed
    val extension = longDuration

    sleepTimer.enable(SleepTimerMode.TimedWithDuration(longDuration))

    // 1) Let the first countdown finish and enter the wake window
    advanceTimeBy(longDuration + 1.seconds)
    runCurrent()
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    sleepTimer.state.value shouldBe SleepTimerState.Disabled

    // 2) A shake now ADDS the configured interval instead of repeating the whole timer
    shakeDetector.shake()
    runCurrent()
    verify(exactly = 1) { playerController.play() }
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithDuration(extension)

    // 3) The extension countdown finishes on its own
    advanceTimeBy(extension + 2.seconds)
    runCurrent()

    coVerify(exactly = 2) { playerController.pauseWithRewind(any()) }
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `a knock extends the timer, and the second knock extends it again`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 1, extensionMinutes = 1)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(1)
    knockDetector.prepared shouldBe false

    // Entering fade-out (2s left) prepares the detector before the grace window opens.
    advanceTimeBy(8.seconds)
    runCurrent()
    knockDetector.prepared shouldBe true

    // First grace window: one knock buys the extension.
    advanceTimeBy(3.seconds)
    runCurrent()
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    knockDetector.knock()
    runCurrent()
    verify(exactly = 1) { playerController.play() }

    // Second grace window — the reported bug: the knock used to stop answering here. The listener
    // must still be prepared and still extend the timer.
    knockDetector.prepared shouldBe true
    advanceTimeBy(1.minutes + 1.seconds)
    runCurrent()
    coVerify(exactly = 2) { playerController.pauseWithRewind(any()) }
    knockDetector.knock()
    runCurrent()
    verify(exactly = 2) { playerController.play() }

    // Third window: nobody wakes, the night ends and the listener is finally released instead of
    // leaving the microphone service up until the process dies.
    advanceTimeBy(1.minutes + 1.minutes + 1.seconds)
    runCurrent()
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    knockDetector.prepared shouldBe false
  }

  @Test
  fun `knock detector stays unarmed during normal playback and prepares once fade-out starts`() = testScope.runTest {
    fadeOutStore.updateData { 5.seconds }
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 1)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(20.seconds))

    // Normal playback well before fade-out (5s left): microphone stays unarmed.
    advanceTimeBy(14.seconds)
    runCurrent()
    knockDetector.prepared shouldBe false
    knockDetector.prepareCount shouldBe 0

    // Crossing into fade-out (<= 5s left) prepares the detector once, before any knock can arrive.
    advanceTimeBy(1.seconds)
    runCurrent()
    knockDetector.prepared shouldBe true
    knockDetector.prepareCount shouldBe 1

    // Additional fade-out ticks do not re-prepare repeatedly.
    advanceTimeBy(2.seconds)
    runCurrent()
    knockDetector.prepareCount shouldBe 1

    // Cancelling the timer releases the detector.
    sleepTimer.disable()
    knockDetector.prepared shouldBe false
    (knockDetector.releaseCount >= 1) shouldBe true
  }

  @Test
  fun `knock detector prepares at the wake window and releases when fade-out duration is zero`() = testScope.runTest {
    fadeOutStore.updateData { 0.seconds }
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 1)
    }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))

    advanceTimeBy(9.seconds)
    runCurrent()
    knockDetector.prepared shouldBe false

    advanceTimeBy(2.seconds)
    runCurrent()
    knockDetector.prepared shouldBe true

    advanceTimeBy(1.minutes + 1.seconds)
    runCurrent()
    knockDetector.prepared shouldBe false
  }

  @Test
  fun `each chapter boundary decrements the count, and the last one disables the timer`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 3))
    advanceTimeBy(1)

    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(2)

    sleepTimer.onChapterBoundaryReached("1:2000")
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)

    sleepTimer.onChapterBoundaryReached("2:3000")
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `re-crossing a boundary already counted does not decrement again`() = testScope.runTest {
    // Media3 re-delivers a boundary message whenever playback reaches it again, so skipping back
    // over a chapter mark you already passed used to burn a second chapter and stop playback early.
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 2))
    advanceTimeBy(1)

    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)

    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)

    // A different boundary still counts.
    sleepTimer.onChapterBoundaryReached("1:2000")
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `arming a new chapter timer counts the same boundary again`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 1))
    advanceTimeBy(1)
    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Disabled

    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 1))
    advanceTimeBy(1)
    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `a boundary reached while no timer is running does nothing`() = testScope.runTest {
    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `a countdown left paused for too long disarms instead of firing on the next session`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(20.minutes))
    advanceTimeBy(1.minutes)

    // User pauses and stops listening for the night.
    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(SleepTimerImpl.STALE_PAUSE_TIMEOUT + 1.minutes)

    sleepTimer.state.value shouldBe SleepTimerState.Disabled

    // Pressing play the next morning must not resurrect it.
    playStateManager.playState = PlayStateManager.PlayState.Playing
    advanceTimeBy(25.minutes)
    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 0) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `a chapter timer disarms when playback stops for good`() = testScope.runTest {
    // The book ends before the next chapter boundary arrives, so the timer would otherwise stay
    // armed forever — firing in a later book and blocking the automatic bedtime timer meanwhile.
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 2))
    advanceTimeBy(1)
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(2)

    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(SleepTimerImpl.STALE_PAUSE_TIMEOUT + 1.minutes)

    sleepTimer.state.value shouldBe SleepTimerState.Disabled
  }

  @Test
  fun `a short pause keeps a chapter timer armed`() = testScope.runTest {
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 2))
    advanceTimeBy(1)

    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(5.minutes)
    playStateManager.playState = PlayStateManager.PlayState.Playing
    advanceTimeBy(1)

    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(2)
  }

  @Test
  fun `reset does not re-arm a chapter timer to its original count`() = testScope.runTest {
    // Skipping back 30s calls reset(). For a duration that means "start the countdown again", but
    // for chapters it used to restore the ORIGINAL count — silently buying back chapters that had
    // already elapsed.
    sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = true) }
    sleepTimer.enable(SleepTimerMode.EndOfChapter(chapters = 3))
    advanceTimeBy(1)
    sleepTimer.onChapterBoundaryReached("0:1000")
    sleepTimer.onChapterBoundaryReached("1:2000")
    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)

    sleepTimer.reset()
    advanceTimeBy(1.seconds)

    sleepTimer.state.value shouldBe SleepTimerState.Enabled.WithEndOfChapter(1)
  }

  @Test
  fun `a store failure during arming disarms the timer and resumes the progress gate`() = testScope.runTest {
    val failingPreferenceStore = object : DataStore<SleepTimerPreference> {
      override val data: Flow<SleepTimerPreference> = flow<SleepTimerPreference> { throw IOException("disk error") }

      override suspend fun updateData(transform: suspend (t: SleepTimerPreference) -> SleepTimerPreference): SleepTimerPreference {
        throw IOException("disk error")
      }
    }
    val failingTimer = SleepTimerImpl(
      playStateManager = playStateManager,
      shakeDetector = shakeDetector,
      sleepTimerPreferenceStore = failingPreferenceStore,
      playerController = playerController,
      progressGate = progressGate,
      knockDetector = knockDetector,
      fadeOutStore = MemoryDataStore(2.seconds),
      sleepTimerSnapshotStore = MemoryDataStore<SleepTimerSnapshot?>(null),
      dispatcherProvider = DispatcherProvider(testDispatcher, testDispatcher, testDispatcher),
    )

    failingTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    runCurrent()

    failingTimer.state.value shouldBe SleepTimerState.Disabled
    progressGate.state.value.counting shouldBe true
    knockDetector.prepared shouldBe false
    coVerify(exactly = 0) { playerController.pauseWithRewind(any()) }
  }

  @Test
  fun `a positive wake window waits before releasing the detector`() = testScope.runTest {
    fadeOutStore.updateData { 0.seconds }
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 1)
    }

    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(10.seconds)
    runCurrent()

    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    knockDetector.prepared shouldBe true
    knockDetector.releaseCount shouldBe 1

    advanceTimeBy(1.minutes + 1.seconds)
    runCurrent()

    knockDetector.prepared shouldBe false
    knockDetector.releaseCount shouldBe 2
  }

  @Test
  fun `a zero wake window releases the detector immediately after the countdown`() = testScope.runTest {
    fadeOutStore.updateData { 0.seconds }
    sleepTimerPreferenceStore.updateData {
      it.copy(shakeEnabled = false, knockEnabled = true, wakeWindowMinutes = 0)
    }

    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(10.seconds)
    runCurrent()

    sleepTimer.state.value shouldBe SleepTimerState.Disabled
    coVerify(exactly = 1) { playerController.pauseWithRewind(any()) }
    knockDetector.prepared shouldBe false
    knockDetector.releaseCount shouldBe 2
  }

  @Test
  fun `resuming after a pause restarts the countdown when auto-reset is on`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { it.copy(autoResetEnabled = true) }
    sleepTimer.enable(SleepTimerMode.TimedWithDuration(10.seconds))
    advanceTimeBy(4.seconds)
    val beforePause = sleepTimer.state.value
    beforePause.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()

    playStateManager.playState = PlayStateManager.PlayState.Paused
    advanceTimeBy(2.seconds)
    playStateManager.playState = PlayStateManager.PlayState.Playing
    advanceTimeBy(1)

    val afterResume = sleepTimer.state.value
    afterResume.shouldBeInstanceOf<SleepTimerState.Enabled.WithDuration>()
    (afterResume.leftDuration > beforePause.leftDuration) shouldBe true
  }

  companion object {

    @BeforeClass
    @JvmStatic
    fun setup() {
      Logger.install(
        object : LogWriter {
          override fun log(
            severity: Logger.Severity,
            message: String,
            throwable: Throwable?,
          ) {
            println(
              buildString {
                append("${severity.name}: ")
                append(message)
                if (throwable != null) {
                  append(", $throwable")
                }
              },
            )
          }
        },
      )
    }
  }
}
