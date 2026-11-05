package voice.core.sleeptimer

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class SleepProgressGateImpl : SleepProgressGate {

  private val _state = MutableStateFlow(SleepProgressGate.State(counting = true, runId = 0L))
  override val state: StateFlow<SleepProgressGate.State> = _state.asStateFlow()

  override fun stopCounting() {
    _state.update { current ->
      if (!current.counting) current else SleepProgressGate.State(counting = false, runId = current.runId + 1)
    }
  }

  override fun resumeCounting() {
    _state.update { current -> current.copy(counting = true) }
  }
}
