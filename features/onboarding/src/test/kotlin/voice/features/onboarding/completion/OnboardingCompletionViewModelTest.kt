package voice.features.onboarding.completion

import androidx.datastore.core.DataStore
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import voice.navigation.Destination
import voice.navigation.Navigator

class OnboardingCompletionViewModelTest {

  private val dispatcher = StandardTestDispatcher()
  private val scope = TestScope(dispatcher)

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun createViewModel(
    store: DataStore<Boolean>,
    navigator: Navigator,
  ) = OnboardingCompletionViewModel(
    onboardingCompletedStore = store,
    navigator = navigator,
  )

  @Test
  fun `next marks onboarding complete and replaces the root`() = scope.runTest {
    val store = MemoryDataStore(false)
    val navigator = mockk<Navigator>(relaxUnitFun = true)
    val viewModel = createViewModel(store, navigator)

    viewModel.next()
    advanceUntilIdle()

    store.data.first() shouldBe true
    verify(exactly = 1) { navigator.setRoot(Destination.BookOverview) }
    verify(exactly = 0) { navigator.goBack() }
  }

  @Test
  fun `back goes back without completing onboarding`() = scope.runTest {
    val store = MemoryDataStore(false)
    val navigator = mockk<Navigator>(relaxUnitFun = true)
    val viewModel = createViewModel(store, navigator)

    viewModel.back()
    advanceUntilIdle()

    store.data.first() shouldBe false
    verify(exactly = 1) { navigator.goBack() }
    verify(exactly = 0) { navigator.setRoot(any()) }
  }
}

private class MemoryDataStore<T>(initial: T) : DataStore<T> {

  private val value = MutableStateFlow(initial)

  override val data: Flow<T> get() = value

  override suspend fun updateData(transform: suspend (t: T) -> T): T {
    return value.updateAndGet { transform(it) }
  }
}
