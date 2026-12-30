package voice.core.sleeptimer

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class SleepProgressGateImpl : SleepProgressGate {

  private val _state = MutableStateFlow(SleepProgressGate.State(counting = true, runId = 0L))
  override val state: StateFlow<SleepProgressGate.State> = _state.asStateFlow()

  override fun stopCounting() {
    _state.update { current ->
      if (!current.counting) current else SleepProgressGate.State(counting = false, runId = nextRunId())
    }
  }

  private fun nextRunId(): Long = synchronized(RUN_IDS) {
    val candidate = maxOf(RUN_IDS.get() + 1L, System.currentTimeMillis())
    RUN_IDS.set(candidate)
    candidate
  }

  override fun restoreStopped(runId: Long) {
    _state.value = SleepProgressGate.State(counting = false, runId = runId)
  }

  override fun resumeCounting() {
    _state.update { current -> current.copy(counting = true) }
  }
}

private val RUN_IDS = AtomicLong(0L)
