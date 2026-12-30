package voice.core.sleeptimer

import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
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
import voice.core.data.sleeptimer.SleepTimerSnapshot
import voice.core.data.store.FadeOutStore
import voice.core.data.store.SleepTimerPreferenceStore
import voice.core.data.store.SleepTimerSnapshotStore
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.playback.playstate.PlayStateManager.PlayState.Playing
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds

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
  @SleepTimerSnapshotStore
  private val sleepTimerSnapshotStore: DataStore<SleepTimerSnapshot?>,
  dispatcherProvider: DispatcherProvider,
) : SleepTimer {

  private val scope = MainScope(dispatcherProvider)
  private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Disabled)
  override val state: StateFlow<SleepTimerState> get() = _state

  private var job: Job? = null
  private var lastMode: SleepTimerMode? = null

  /**
   * Monotonic clock for the countdown. The remaining time is derived from an anchor plus elapsed
   * wall time instead of subtracting nominal tick lengths, so delayed ticks do not make the timer
   * finish late. Internal var so unit tests can drive it from the coroutine test scheduler.
   */
  internal var monotonicNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() }

  /** Wall clock used only to persist the timer across process deaths. Internal for tests. */
  internal var currentTimeMillis: () -> Long = { System.currentTimeMillis() }
  private var anchorNanos: Long = 0L
  private var anchorRemaining: Duration = Duration.ZERO
  private var anchorRunning: Boolean = false
  private var activeFadeOutDuration: Duration = Duration.ZERO
  private var activeFullDuration: Duration = Duration.ZERO
  private var activeArmedDuration: Duration = Duration.ZERO
  private var activeTailStarted: Boolean = false
  private var knockPrepared: Boolean = false
  private var snapshotWriteJob: Job? = null

  /** Completed once we had the chance to restore a timer left by a previous process. */
  private val restored = CompletableDeferred<Unit>()

  /** Boundaries already counted by the CURRENT timer; cleared whenever a timer is armed or dropped. */
  private val countedBoundaries = mutableSetOf<String>()

  init {
    scope.launch {
      try {
        restoreFromSnapshot()
      } finally {
        restored.complete(Unit)
      }
    }
  }

  override suspend fun awaitRestored() {
    restored.await()
  }

  override fun enable(mode: SleepTimerMode) {
    disable() // cancel any active job first
    lastMode = mode
    Logger.i("Temporizador de sueño activado: ${mode.describe()}")

    job = scope.launch {
      try {
        when (mode) {
          is SleepTimerMode.TimedWithDuration -> {
            startCountdown(mode.duration)
          }
          SleepTimerMode.TimedWithDefault -> {
            val pref = sleepTimerPreferenceStore.data.first()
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
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // A DataStore read (preferences or fade-out) can fail before the countdown starts. Leaving
        // the timer Enabled would block the automatic bedtime timer forever; clean up like disable().
        Logger.e(e, "Sleep timer failed; disarming")
        disable()
      }
    }
  }

  override fun extend(extra: Duration) {
    if (_state.value !is SleepTimerState.Enabled.WithDuration) return
    if (extra <= Duration.ZERO) return
    val previous = currentRemaining()
    val extended = previous + extra
    anchorCountdown(extended, running = anchorRunning)
    activeFullDuration += extra
    (lastMode as? SleepTimerMode.TimedWithDuration)?.let { lastMode = it.copy(duration = it.duration + extra) }
    // Leaving the fade stretch: old enable()-based extension reset the volume to full and no longer
    // needs the microphone prepared; releasing it here re-prepares it when fade-out starts again.
    if (previous < activeFadeOutDuration) {
      playerController.setVolume(1F)
    }
    if (knockPrepared && extended > activeFadeOutDuration) {
      knockPrepared = false
      knockDetector.release()
    }
    Logger.i("Temporizador de sueño extendido: $extra (quedan $extended)")
    _state.value = SleepTimerState.Enabled.WithDuration(extended)
    persistSnapshot(extended, counting = anchorRunning)
  }

  private fun anchorCountdown(
    remaining: Duration,
    running: Boolean = true,
  ) {
    anchorRemaining = remaining
    anchorNanos = monotonicNanos()
    anchorRunning = running
  }

  private fun currentRemaining(): Duration {
    if (!anchorRunning) return anchorRemaining
    val elapsed = (monotonicNanos() - anchorNanos).coerceAtLeast(0L).nanoseconds
    return (anchorRemaining - elapsed).coerceAtLeast(Duration.ZERO)
  }

  override fun disable() {
    job?.cancel()
    job = null
    lastMode = null
    anchorCountdown(Duration.ZERO, running = false)
    activeFadeOutDuration = Duration.ZERO
    activeFullDuration = Duration.ZERO
    activeArmedDuration = Duration.ZERO
    activeTailStarted = false
    knockPrepared = false
    countedBoundaries.clear()
    knockDetector.release()
    if (_state.value.enabled) {
      Logger.i("Temporizador de sueño desactivado")
    }
    _state.value = SleepTimerState.Disabled
    persistSnapshot(null)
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
   * Opens the microphone foreground service as the fade-out begins so it is ready before the grace
   * window opens, without keeping the microphone armed during normal listening.
   */
  private fun prepareKnockListener(preference: SleepTimerPreference) {
    if (preference.knockEnabled) knockDetector.prepare()
  }

  /**
   * Restores an armed timer left behind by a killed process. The deadline is reconstructed from
   * wall clock ([SleepTimerSnapshot.savedAtEpochMillis]), so time spent dead still counts; a timer
   * in tail keeps its original gate run id and therefore the existing `SleepStop` floor.
   */
  private suspend fun restoreFromSnapshot() {
    val snapshot = runCatching { sleepTimerSnapshotStore.data.first() }.getOrNull() ?: return
    if (_state.value.enabled) return
    val elapsed = (currentTimeMillis() - snapshot.savedAtEpochMillis).coerceAtLeast(0L).milliseconds
    if (elapsed > MAX_RESTORE_AGE) {
      Logger.i("Temporizador de sueño viejo descartado al restaurar (${elapsed.inWholeMinutes} min)")
      persistSnapshot(null)
      return
    }
    val savedFull = snapshot.fullDurationMillis.milliseconds
    val savedArmed = snapshot.armedDurationMillis.milliseconds
    if (!snapshot.counting) {
      if (elapsed > MAX_PAUSED_RESTORE_AGE) {
        persistSnapshot(null)
        return
      }
      Logger.i("Temporizador de sueño restaurado en pausa: ${snapshot.remainingMillis} ms restantes")
      lastMode = SleepTimerMode.TimedWithDuration(savedFull)
      job = scope.launch {
        startCountdown(
          duration = savedArmed,
          restored = RestoredCountdown(
            remaining = snapshot.remainingMillis.milliseconds,
            fullDuration = savedFull,
            tailStarted = snapshot.tailStarted,
            tailRunId = snapshot.tailRunId,
            wasCounting = false,
          ),
        )
      }
      return
    }
    val remaining = snapshot.remainingMillis.milliseconds - elapsed
    if (remaining > Duration.ZERO) {
      Logger.i("Temporizador de sueño restaurado: quedan ${remaining.inWholeSeconds} s")
      lastMode = SleepTimerMode.TimedWithDuration(savedFull)
      job = scope.launch {
        startCountdown(
          duration = savedArmed,
          restored = RestoredCountdown(
            remaining = remaining,
            fullDuration = savedFull,
            tailStarted = snapshot.tailStarted,
            tailRunId = snapshot.tailRunId,
          ),
        )
      }
      return
    }
    val expiredAgo = -remaining
    if (expiredAgo <= EXPIRED_ENFORCE_WINDOW) {
      Logger.i("Temporizador de sueño venció mientras la app estaba cerrada; se detendrá al reanudar")
      job = scope.launch { enforceExpired(snapshot, waitFor = EXPIRED_ENFORCE_WINDOW - expiredAgo) }
    } else {
      Logger.i("Temporizador de sueño vencido hace ${expiredAgo.inWholeMinutes} min; se descarta")
      persistSnapshot(null)
    }
  }

  /**
   * The armed timer ran out while the process was dead. Keep it armed (so the auto timer does not
   * arm a new one on top) for a short grace window; the next time playback starts it stops right
   * away. If playback does not come back within the window the night is over and it is cleared.
   */
  private suspend fun enforceExpired(
    snapshot: SleepTimerSnapshot,
    waitFor: Duration,
  ) {
    activeArmedDuration = snapshot.armedDurationMillis.milliseconds
    activeFullDuration = snapshot.fullDurationMillis.milliseconds
    lastMode = SleepTimerMode.TimedWithDuration(activeFullDuration)
    _state.value = SleepTimerState.Enabled.WithDuration(Duration.ZERO)
    val playing = withTimeoutOrNull(waitFor) {
      if (playStateManager.playState == Playing) true else playStateManager.flow.first { it == Playing }
      true
    } != null
    if (!playing) {
      disable()
      return
    }
    Logger.i("Temporizador de sueño vencido: deteniendo reproducción al reanudar")
    val fadeOutDuration = fadeOutStore.data.first()
    _state.value = SleepTimerState.Disabled
    anchorCountdown(Duration.ZERO, running = false)
    activeFadeOutDuration = Duration.ZERO
    activeFullDuration = Duration.ZERO
    activeArmedDuration = Duration.ZERO
    activeTailStarted = false
    lastMode = null
    persistSnapshot(null)
    progressGate.resumeCounting()
    playerController.setVolume(1f)
    playerController.pauseWithRewind(fadeOutDuration)
    if (sleepTimerPreferenceStore.data.first().knockEnabled) knockDetector.release()
  }

  private fun persistSnapshot(
    remaining: Duration?,
    counting: Boolean = anchorRunning,
  ) {
    val snapshot = remaining?.takeIf { activeArmedDuration > Duration.ZERO }?.let {
      SleepTimerSnapshot(
        armedDurationMillis = activeArmedDuration.inWholeMilliseconds,
        fullDurationMillis = activeFullDuration.inWholeMilliseconds,
        remainingMillis = it.inWholeMilliseconds,
        savedAtEpochMillis = currentTimeMillis(),
        counting = counting,
        tailStarted = activeTailStarted,
        tailRunId = if (activeTailStarted) progressGate.state.value.runId else 0L,
      )
    }
    val previous = snapshotWriteJob
    snapshotWriteJob = scope.launch {
      previous?.join()
      runCatching { sleepTimerSnapshotStore.updateData { snapshot } }
        .onFailure { Logger.w(it, "Could not persist the sleep timer snapshot") }
    }
  }

  private data class RestoredCountdown(
    val remaining: Duration,
    val fullDuration: Duration,
    val tailStarted: Boolean,
    val tailRunId: Long,
    val wasCounting: Boolean = true,
  )

  private suspend fun startCountdown(
    duration: Duration,
    restored: RestoredCountdown? = null,
  ) {
    Logger.d("startCountdown(duration=$duration, restored=$restored)")
    val initialRemaining = restored?.remaining ?: duration
    anchorCountdown(initialRemaining)
    activeArmedDuration = duration
    activeFullDuration = restored?.fullDuration ?: duration
    var left = initialRemaining
    _state.value = SleepTimerState.Enabled.WithDuration(left)
    playerController.setVolume(1F)

    val preference = sleepTimerPreferenceStore.data.first()
    val fadeOutDuration = fadeOutStore.data.first()
    activeFadeOutDuration = fadeOutDuration
    val autoResetEnabled = preference.autoResetEnabled
    // The last stretch of the timer plays but does not move the saved position: by then the
    // listener is probably asleep, and "where I am" would otherwise jump to the end of a timer
    // nobody heard. When the tail is empty (0 % or 0 min) nothing changes.
    val tail = preference.uncountedTail(duration)
    var tailStarted = restored?.tailStarted == true
    knockPrepared = false
    if (tailStarted) {
      progressGate.restoreStopped(restored?.tailRunId ?: 0L)
    } else {
      progressGate.resumeCounting()
      if (tail >= duration && duration > Duration.ZERO) {
        tailStarted = true
        progressGate.stopCounting()
      }
    }
    activeTailStarted = tailStarted
    persistSnapshot(left, counting = true)
    var interval = 500.milliseconds
    var sawPlayback = playStateManager.playState == Playing
    // A timer restored while the service was not yet playing must keep running against its
    // wall-clock deadline, and resuming must not trigger the auto-reset (that pause was a process
    // death, not the listener putting the book down).
    var waitingForRestoredPlayback = restored?.wasCounting == true && !sawPlayback

    while (left > Duration.ZERO) {
      if (waitingForRestoredPlayback) {
        val wait = currentRemaining().coerceAtMost(STALE_PAUSE_TIMEOUT)
        if (wait <= Duration.ZERO) break
        val playing = withTimeoutOrNull(wait) { playStateManager.flow.first { it == Playing } } != null
        waitingForRestoredPlayback = false
        if (!playing) {
          if (currentRemaining() > Duration.ZERO) {
            Logger.i("Playback stayed paused for $STALE_PAUSE_TIMEOUT — disabling the restored sleep timer")
            disable()
            return
          }
          break
        }
        sawPlayback = true
        left = currentRemaining()
        if (left <= Duration.ZERO) break
      }
      val wasPaused = playStateManager.playState != Playing
      if (wasPaused) {
        // Freeze the remaining time while paused; without re-anchoring, the paused stretch would
        // still count against the timer.
        left = currentRemaining()
        anchorCountdown(left, running = false)
        persistSnapshot(left, counting = false)
        if (!suspendUntilPlaying()) {
          // Nothing resumed for a long time: the user paused and stopped listening. Keeping the timer
          // armed means it fires against the NEXT listening session — pause at 11pm, press play on
          // the bus next morning, and playback stops 20 minutes into the commute.
          Logger.i("Playback stayed paused for $STALE_PAUSE_TIMEOUT — disabling the sleep timer")
          disable()
          return
        }
        sawPlayback = true
        if (autoResetEnabled && !tailStarted) {
          Logger.i("Playback resumed from pause — resetting sleep timer to $activeFullDuration")
          left = activeFullDuration
          anchorCountdown(activeFullDuration)
          _state.value = SleepTimerState.Enabled.WithDuration(left)
          playerController.setVolume(1F)
          interval = 500.milliseconds
          tailStarted = false
          activeTailStarted = false
          progressGate.resumeCounting()
          persistSnapshot(left, counting = true)
          continue
        }
        anchorCountdown(left)
        persistSnapshot(left, counting = true)
      }
      if (!tailStarted && left <= tail) {
        tailStarted = true
        activeTailStarted = true
        Logger.i("Sleep tail started ($tail left): progress is no longer saved")
        progressGate.stopCounting()
        persistSnapshot(left, counting = true)
      }
      if (!knockPrepared && left <= fadeOutDuration) {
        knockPrepared = true
        prepareKnockListener(preference)
      }
      if (left < fadeOutDuration) {
        interval = 200.milliseconds
        updateVolume(left, fadeOutDuration)
      } else {
        interval = 500.milliseconds
      }
      delay(minOf(interval, left))
      left = currentRemaining()
      _state.value = SleepTimerState.Enabled.WithDuration(left)
    }
    anchorCountdown(Duration.ZERO, running = false)
    activeFadeOutDuration = Duration.ZERO
    activeTailStarted = false
    persistSnapshot(null)
    if (sawPlayback && !knockPrepared) {
      prepareKnockListener(preference)
    }
    playerController.setVolume(1f)
    _state.value = SleepTimerState.Disabled

    if (sawPlayback) {
      playerController.pauseWithRewind(fadeOutDuration)
    }

    val woke = if (sawPlayback) awaitWakeSignal(preference) else false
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

    /** Older than this and a snapshot cannot belong to the current night. */
    val MAX_RESTORE_AGE = 12.hours

    /** Matches the stale pause timeout: a timer paused longer than this would have been dropped. */
    val MAX_PAUSED_RESTORE_AGE = STALE_PAUSE_TIMEOUT

    /**
     * A timer that expired while the process was dead is enforced on the next playback start for
     * this long; after that it is stale and must not pause a listening session the next day.
     */
    val EXPIRED_ENFORCE_WINDOW = 30.minutes
  }
}

private fun SleepTimerMode.describe(): String = when (this) {
  is SleepTimerMode.TimedWithDuration -> "duración ${duration.inWholeMinutes} min"
  SleepTimerMode.TimedWithDefault -> "duración predeterminada"
  is SleepTimerMode.EndOfChapter -> "fin de capítulo ($chapters restantes)"
}
