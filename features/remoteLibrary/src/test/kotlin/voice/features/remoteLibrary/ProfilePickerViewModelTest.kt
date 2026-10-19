package voice.features.remoteLibrary

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.foldersync.FolderSync
import voice.core.foldersync.ProfileDirectory
import voice.features.remoteLibrary.profile.ProfilePickerViewModel
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

class ProfilePickerViewModelTest {

  private val scope = TestScope()
  private val dispatcher = StandardTestDispatcher(scope.testScheduler)
  private val directory = mockk<ProfileDirectory>(relaxUnitFun = true) { coEvery { list("src1") } returns listOf("ana", "luis") }
  private val profileStore = MemoryDataStore<String?>(null)
  private val folderSync = mockk<FolderSync>(relaxUnitFun = true)
  private val navigator = mockk<Navigator> {
    every { goTo(any()) } just runs
    every { setRoot(any()) } just runs
  }

  private fun viewModel(origin: Origin) = ProfilePickerViewModel(
    directory = directory,
    profileStore = profileStore,
    folderSync = folderSync,
    navigator = navigator,
    sourceId = "src1",
    origin = origin,
    dispatcherProvider = DispatcherProvider(main = dispatcher, io = dispatcher, mainImmediate = dispatcher),
  )

  @Test
  fun `lists the server's profiles`() = scope.runTest {
    val viewModel = viewModel(Origin.Default)
    advanceUntilIdle()

    viewModel.state.value.profiles shouldContainExactly listOf("ana", "luis")
  }

  @Test
  fun `choosing a profile stores it, requests a sync and returns to the library`() = scope.runTest {
    val viewModel = viewModel(Origin.Default)

    viewModel.choose("ana")
    advanceUntilIdle()

    profileStore.data.first() shouldBe "ana"
    verify { folderSync.requestSync() }
    verify { navigator.setRoot(Destination.BookOverview) }
  }

  @Test
  fun `creating a profile makes the collection then chooses it, and onboarding continues to completion`() = scope.runTest {
    val viewModel = viewModel(Origin.Onboarding)

    viewModel.create(" nico ")
    advanceUntilIdle()

    coVerify { directory.create("src1", "nico") }
    profileStore.data.first() shouldBe "nico"
    verify { navigator.goTo(Destination.OnboardingCompletion) }
  }

  @Test
  fun `an invalid name is refused with an error`() = scope.runTest {
    val viewModel = viewModel(Origin.Default)

    viewModel.create("a/b")
    advanceUntilIdle()

    viewModel.state.value.invalidName shouldBe true
    coVerify(exactly = 0) { directory.create(any(), any()) }
    profileStore.data.first() shouldBe null
  }
}
