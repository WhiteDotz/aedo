package voice.core.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import voice.core.data.ThemeMode
import voice.core.data.store.ThemeModeStore

/**
 * The theme mode as the UI sees it. [start] reads the store synchronously and applies the AppCompat
 * night mode before any activity exists, so a forced mode neither recreates the first activity nor
 * flashes the system scheme in the first frame; later changes of the store follow asynchronously.
 */
@SingleIn(AppScope::class)
@Inject
class ThemeModeState(
  @ThemeModeStore
  private val store: DataStore<ThemeMode>,
  private val scope: CoroutineScope,
) {

  private val current = MutableStateFlow(ThemeMode.SYSTEM)
  val mode: StateFlow<ThemeMode> = current.asStateFlow()

  fun start() {
    applyMode(runBlocking { store.data.first() })
    store.data
      .distinctUntilChanged()
      .onEach { mode -> applyMode(mode) }
      .launchIn(scope)
  }

  private fun applyMode(mode: ThemeMode) {
    AppCompatDelegate.setDefaultNightMode(mode.nightMode())
    current.value = mode
  }
}
