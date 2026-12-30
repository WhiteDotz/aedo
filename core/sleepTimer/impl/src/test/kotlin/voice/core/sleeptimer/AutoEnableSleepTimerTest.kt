package voice.core.sleeptimer

import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.playback.playstate.PlayStateManager
import voice.core.playback.playstate.PlayStateManager.PlayState
import voice.core.sleeptimer.SleepTimerMode.TimedWithDuration
import voice.core.sleeptimer.impl.MemoryDataStore
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AutoEnableSleepTimerTest {

  private val testDispatcher = StandardTestDispatcher()
  private val testScope = TestScope(testDispatcher)
  private val sleepTimerPreferenceStore = MemoryDataStore(SleepTimerPreference.Default)
  private val playStateManager = PlayStateManager()
  private val timerState = MutableStateFlow<SleepTimerState>(SleepTimerState.Disabled)
  private val sleepTimer = mockk<SleepTimer> {
    every { state } returns timerState
    coEvery { awaitRestored() } just Runs
    every { enable(any()) } answers {
      timerState.value = when (val mode = firstArg<SleepTimerMode>()) {
        is TimedWithDuration -> SleepTimerState.Enabled.WithDuration(mode.duration)
        SleepTimerMode.TimedWithDefault -> SleepTimerState.Enabled.WithDuration(5.seconds)
        is SleepTimerMode.EndOfChapter -> SleepTimerState.Enabled.WithEndOfChapter(mode.chapters)
      }
    }
  }

  private fun prefs(
    enabled: Boolean,
    start: LocalTime = LocalTime.of(22, 0),
    end: LocalTime = LocalTime.of(6, 0),
    duration: Duration = 30.minutes,
  ) = SleepTimerPreference(
    autoSleepTimerEnabled = enabled,
    autoSleepStartTime = start,
    autoSleepEndTime = end,
    duration = duration,
  )

  private fun sutAt(instant: String = "2020-01-01T23:00:00Z"): AutoEnableSleepTimer {
    return AutoEnableSleepTimer(
      sleepTimerPreferenceStore = sleepTimerPreferenceStore,
      playStateManager = playStateManager,
      sleepTimer = sleepTimer,
      clock = Clock.fixed(Instant.parse(instant), ZoneId.of("UTC")),
      scope = testScope.backgroundScope,
    )
  }

  @Test
  fun `enables when playing and in time window`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }

    sutAt().onAppStart(mockk())
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }
  }

  @Test
  fun `does nothing when sleeptimer is disabled`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = false) }

    sutAt().onAppStart(mockk())
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 0) { sleepTimer.enable(any()) }
  }

  @Test
  fun `does not arm while a timer is active`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }
    timerState.value = SleepTimerState.Enabled.WithDuration(10.minutes)

    sutAt().onAppStart(mockk())
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 0) { sleepTimer.enable(any()) }
  }

  @Test
  fun `outside range does nothing`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }

    sutAt(instant = "2020-01-01T12:00:00Z").onAppStart(mockk())
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 0) { sleepTimer.enable(any()) }
  }

  @Test
  fun `midnight boundary arms inside the wrapped window`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }

    sutAt(instant = "2020-01-02T00:00:00Z").onAppStart(mockk())
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }
  }

  @Test
  fun `cold start while playing arms`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }
    playStateManager.playState = PlayState.Playing

    sutAt().onAppStart(mockk())
    advanceUntilIdle()
    yield()

    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }
  }

  @Test
  fun `auto timer arms only on Playing transition if already playing`() = testScope.runTest {
    sleepTimerPreferenceStore.updateData { prefs(enabled = true) }
    playStateManager.playState = PlayState.Playing

    sutAt().onAppStart(mockk())
    advanceUntilIdle()
    yield()
    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }

    // The timer is cancelled while playback keeps playing: StateFlow does not re-emit Playing,
    // so the automatic timer must not immediately arm itself again without a real transition.
    timerState.value = SleepTimerState.Disabled
    advanceUntilIdle()
    yield()
    verify(exactly = 1) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }

    playStateManager.playState = PlayState.Paused
    advanceUntilIdle()
    yield()
    playStateManager.playState = PlayState.Playing
    advanceUntilIdle()
    yield()

    verify(exactly = 2) { sleepTimer.enable(SleepTimerMode.TimedWithDefault) }
  }
}
