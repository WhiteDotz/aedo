package voice.core.sleeptimer

import androidx.datastore.core.DataStore
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.data.sleeptimer.SleepTimerPreference
import voice.core.data.store.FadeOutStore
import voice.core.data.store.SleepTimerPreferenceStore
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.playback.playstate.PlayStateManager.PlayState.Playing
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class SleepTimerImpl internal constructor(
  private val playStateManager: PlayStateManager,
  private val shakeDetector: ShakeDetector,
  @SleepTimerPreferenceStore
  private val sleepTimerPreferenceStore: DataStore<SleepTimerPreference>,
  private val playerController: PlayerController,
  private val progressGate: SleepProgressGate,
  private val knockDetector: KnockDetector,
  @FadeOutStore
  private val fadeOutStore: DataStore<Duration>,
  dispatcherProvider: DispatcherProvider,
) : SleepTimer {

  private val scope = MainScope(dispatcherProvider)
  private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Disabled)
  override val state: StateFlow<SleepTimerState> get() = _state

  private var job: Job? = null
  private var lastMode: SleepTimerMode? = null

  /** Boundaries already counted by the CURRENT timer; cleared whenever a timer is armed or dropped. */
  private val countedBoundaries = mutableSetOf<String>()

  override fun enable(mode: SleepTimerMode) {
    disable() // cancel any active job first
    lastMode = mode
    Logger.i("Temporizador de sueño activado: ${mode.describe()}")

    job = scope.launch {
      when (mode) {
        is SleepTimerMode.TimedWithDuration -> {
          prepareKnockListener()
          startCountdown(mode.duration)
        }
        SleepTimerMode.TimedWithDefault -> {
          val pref = sleepTimerPreferenceStore.data.first()
          prepareKnockListener(pref)
          startCountdown(pref.duration)
        }
        is SleepTimerMode.EndOfChapter -> {
          _state.value = SleepTimerState.Enabled.WithEndOfChapter(mode.chapters)
          // A chapter timer has no countdown to expire, so without this it stays armed forever when
          // the boundary never arrives — the book ends first, or the user just stops listening. It
          // would then fire in some later session, and meanwhile block the automatic bedtime timer,
          // which refuses to arm while a timer is active.
          disableWhenPlaybackStopsForGood()
        }
      }
    }
  }

  override fun disable() {
    job?.cancel()
    job = null
    lastMode = null
    countedBoundaries.clear()
    knockDetector.release()
    if (_state.value.enabled) {
      Logger.i("Temporizador de sueño desactivado")
    }
    _state.value = SleepTimerState.Disabled
    // A timer that is dropped (by the user, by a stale pause, by the end of the grace window) must
    // hand progress back: otherwise the tail of a cancelled timer keeps the book frozen in place.
    progressGate.resumeCounting()
    playerController.setVolume(1F)
  }

  override fun reset() {
    val mode = lastMode ?: return
    // Only a duration can be "reset to full". Re-enabling an EndOfChapter timer would restore the
    // ORIGINAL chapter count, so skipping back 30s with 1 of 3 chapters left would silently buy
    // two more chapters. The volume observer already guards this way; doing it here covers the
    // skip-seek callers too.
    if (_state.value !is SleepTimerState.Enabled.WithDuration) return
    scope.launch {
      if (!sleepTimerPreferenceStore.data.first().autoResetEnabled) return@launch
      enable(mode)
    }
  }

  /**
   * Opens the microphone service NOW, while the sleep-timer sheet is still on screen: Android 14+ refuses a
   * microphone foreground service started from the background, which is exactly where the app is when the
   * countdown ends. The capture itself only begins in the grace window.
   */
  private suspend fun prepareKnockListener() {
    if (sleepTimerPreferenceStore.data.first().knockEnabled) knockDetector.prepare()
  }

  private fun prepareKnockListener(preference: SleepTimerPreference) {
    if (preference.knockEnabled) knockDetector.prepare()
  }

  private suspend fun startCountdown(duration: Duration) {
    Logger.d("startCountdown(duration=$duration)")
    var left = duration
    _state.value = SleepTimerState.Enabled.WithDuration(left)
    playerController.setVolume(1F)

    val preference = sleepTimerPreferenceStore.data.first()
    val fadeOutDuration = fadeOutStore.data.first()
    val autoResetEnabled = preference.autoResetEnabled
    // The last stretch of the timer plays but does not move the saved position: by then the
    // listener is probably asleep, and "where I am" would otherwise jump to the end of a timer
    // nobody heard. When the tail is empty (0 % or 0 min) nothing changes.
    val tail = preference.uncountedTail(duration)
    var tailStarted = false
    progressGate.resumeCounting()
    if (tail >= duration && duration > Duration.ZERO) {
      tailStarted = true
      progressGate.stopCounting()
    }
    var interval = 500.milliseconds

    while (left > Duration.ZERO) {
      val wasPaused = playStateManager.playState != Playing
      if (!suspendUntilPlaying()) {
        // Nothing resumed for a long time: the user paused and stopped listening. Keeping the timer
        // armed means it fires against the NEXT listening session — pause at 11pm, press play on
        // the bus next morning, and playback stops 20 minutes into the commute.
        Logger.i("Playback stayed paused for $STALE_PAUSE_TIMEOUT — disabling the sleep timer")
        disable()
        return
      }
      if (wasPaused && autoResetEnabled) {
        Logger.i("Playback resumed from pause — resetting sleep timer to $duration")
        left = duration
        _state.value = SleepTimerState.Enabled.WithDuration(left)
        playerController.setVolume(1F)
        interval = 500.milliseconds
        tailStarted = false
        progressGate.resumeCounting()
        continue
      }
      if (!tailStarted && left <= tail) {
        tailStarted = true
        Logger.i("Sleep tail started ($tail left): progress is no longer saved")
        progressGate.stopCounting()
      }
      if (left < fadeOutDuration) {
        interval = 200.milliseconds
        updateVolume(left, fadeOutDuration)
      }
      delay(interval)
      left = max((left - interval).inWholeMilliseconds, 0).milliseconds
      _state.value = SleepTimerState.Enabled.WithDuration(left)
    }
    playerController.setVolume(1f)
    _state.value = SleepTimerState.Disabled

    playerController.pauseWithRewind(fadeOutDuration)

    val woke = awaitWakeSignal(preference)
    playerController.setVolume(1F)
    if (woke) {
      // By default a shake or a knock buys the same stretch the listener had armed; a stored value
      // overrides it for those who want a fixed, shorter wake-up call.
      val extension = if (preference.extensionMinutes > 0) preference.extensionMinutes.minutes else duration
      Logger.i("Wake signal detected — extending the sleep timer by $extension")
      progressGate.resumeCounting()
      playerController.play()
      startCountdown(extension)
    } else {
      // Nobody moved: the night is over. Hand the gate back so the next morning saves normally.
      progressGate.resumeCounting()
      // The prepared knock service has no next grace window to serve; keeping it would leave a
      // foreground notification up until the process dies. Detect() itself never stops it — the
      // extension path needs it alive — so the cleanup belongs to whoever knows the chain is over.
      if (preference.knockEnabled) knockDetector.release()
    }
  }

  /**
   * Waits during the grace window for a shake or a knock and returns true if one arrives. Both
   * detectors are cancelled the moment the other one wins, so the accelerometer and the microphone
   * never stay open past the signal.
   */
  private suspend fun awaitWakeSignal(preference: SleepTimerPreference): Boolean {
    if (!preference.shakeEnabled && !preference.knockEnabled) return false
    if (preference.wakeWindowMinutes <= 0) return false
    val window = preference.wakeWindowMinutes.coerceIn(
      SleepTimerPreference.MIN_WAKE_WINDOW_MINUTES,
      SleepTimerPreference.MAX_WAKE_WINDOW_MINUTES,
    ).minutes
    Logger.d("Waiting $window for a shake or a knock...")
    val detected = withTimeoutOrNull(window) {
      coroutineScope {
        val signal = CompletableDeferred<Unit>()
        val detectors = buildList {
          if (preference.shakeEnabled) {
            add(
              launch {
                shakeDetector.detect()
                signal.complete(Unit)
              },
            )
          }
          if (preference.knockEnabled) {
            add(
              launch {
                knockDetector.detect()
                signal.complete(Unit)
              },
            )
          }
        }
        signal.await()
        detectors.forEach { it.cancel() }
      }
      true
    }
    return detected != null
  }

  private fun updateVolume(
    left: Duration,
    fadeOutDuration: Duration,
  ) {
    val percentage = (left / fadeOutDuration).toFloat().coerceIn(0f, 1f)
    val volume = 1 - FastOutSlowInInterpolator().getInterpolation(1 - percentage)
    playerController.setVolume(volume)
  }

  private suspend fun disableWhenPlaybackStopsForGood() {
    while (true) {
      playStateManager.flow.first { it != Playing }
      if (!suspendUntilPlaying()) {
        Logger.i("Playback stayed paused for $STALE_PAUSE_TIMEOUT — disabling the chapter sleep timer")
        disable()
        return
      }
    }
  }

  /** @return false if playback did not resume within [STALE_PAUSE_TIMEOUT]. */
  private suspend fun suspendUntilPlaying(): Boolean {
    if (playStateManager.playState == Playing) return true
    Logger.i("Not playing. Waiting for playback to continue.")
    val resumed = withTimeoutOrNull(STALE_PAUSE_TIMEOUT) {
      playStateManager.flow.first { it == Playing }
    } != null
    if (resumed) Logger.i("Playback resumed.")
    return resumed
  }

  override fun onChapterBoundaryReached(boundaryId: String) {
    val current = _state.value
    if (current !is SleepTimerState.Enabled.WithEndOfChapter) return
    // Media3 boundary messages are re-delivered whenever playback reaches the position again, so
    // rewinding back over a boundary already counted would decrement a second time and end the
    // timer a whole chapter early.
    if (!countedBoundaries.add(boundaryId)) return
    val next = current.chaptersRemaining - 1
    if (next > 0) {
      _state.value = SleepTimerState.Enabled.WithEndOfChapter(next)
    } else {
      disable()
    }
  }

  internal companion object {
    /** Long enough that a normal interruption (door, kettle, phone call) keeps the timer armed. */
    val STALE_PAUSE_TIMEOUT = 30.minutes
  }
}

private fun SleepTimerMode.describe(): String = when (this) {
  is SleepTimerMode.TimedWithDuration -> "duración ${duration.inWholeMinutes} min"
  SleepTimerMode.TimedWithDefault -> "duración predeterminada"
  is SleepTimerMode.EndOfChapter -> "fin de capítulo ($chapters restantes)"
}
