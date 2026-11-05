package voice.core.sleeptimer

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The microphone lives in its own short-lived foreground service, so the knock it hears has to
 * cross a process-internal boundary that DI does not own. A shared flow keeps both sides free of
 * each other: the service emits, the timer waits.
 */
public object SleepWakeSignals {

  private val _knocks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

  /** Emits once per detected knock pattern. */
  public val knocks: SharedFlow<Unit> = _knocks.asSharedFlow()

  public fun knockDetected() {
    _knocks.tryEmit(Unit)
  }
}
