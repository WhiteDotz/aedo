package voice.core.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.datastore.core.DataStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.ThemeMode

@RunWith(AndroidJUnit4::class)
class ThemeModeStateTest {

  private val store = MemoryStore(ThemeMode.BLACK)
  private val scope = TestScope(StandardTestDispatcher())
  private val state = ThemeModeState(store, scope)

  @After
  fun resetNightMode() {
    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
  }

  @Test
  fun `before start the state is the system mode`() {
    state.mode.value shouldBe ThemeMode.SYSTEM
  }

  @Test
  fun `start applies the stored mode before returning, without the scope running`() {
    state.start()

    // nothing on the scope has run yet: the first activity sees this value
    state.mode.value shouldBe ThemeMode.BLACK
    AppCompatDelegate.getDefaultNightMode() shouldBe AppCompatDelegate.MODE_NIGHT_YES
  }

  @Test
  fun `later changes of the store reach the state and the night mode`() = runTest {
    state.start()

    store.updateData { ThemeMode.LIGHT }.let { }
    scope.testScheduler.advanceUntilIdle()

    state.mode.value shouldBe ThemeMode.LIGHT
    AppCompatDelegate.getDefaultNightMode() shouldBe AppCompatDelegate.MODE_NIGHT_NO
  }

  private class MemoryStore<T>(initial: T) : DataStore<T> {
    private val value = MutableStateFlow(initial)
    override val data: Flow<T> get() = value
    override suspend fun updateData(transform: suspend (t: T) -> T): T = transform(value.value).also { value.value = it }
  }
}
