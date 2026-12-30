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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.foldersync.FolderSync
import voice.core.foldersync.ProfileDirectory
import voice.features.remoteLibrary.profile.ProfilePickerViewModel
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin
import java.io.IOException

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

  @Test
  fun `switching to a different profile asks for confirmation first`() = scope.runTest {
    profileStore.updateData { "ana" }
    val viewModel = viewModel(Origin.Default)
    advanceUntilIdle()

    viewModel.requestChoose("luis")
    viewModel.state.value.pendingSwitch shouldBe "luis"
    profileStore.data.first() shouldBe "ana"
    verify(exactly = 0) { navigator.setRoot(any()) }

    viewModel.confirmSwitch()
    runCurrent()
    profileStore.data.first() shouldBe "luis"
    viewModel.state.value.success shouldBe "luis"
    verify(exactly = 0) { navigator.setRoot(any()) }

    advanceUntilIdle()
    verify(exactly = 1) { navigator.setRoot(Destination.BookOverview) }
  }

  @Test
  fun `cancelling the switch keeps the current profile`() = scope.runTest {
    profileStore.updateData { "ana" }
    val viewModel = viewModel(Origin.Default)
    advanceUntilIdle()

    viewModel.requestChoose("luis")
    viewModel.cancelSwitch()

    viewModel.state.value.pendingSwitch shouldBe null
    profileStore.data.first() shouldBe "ana"
    advanceUntilIdle()
    verify(exactly = 0) { navigator.setRoot(any()) }
  }

  @Test
  fun `asking for the current profile switches without confirmation`() = scope.runTest {
    profileStore.updateData { "ana" }
    val viewModel = viewModel(Origin.Default)
    advanceUntilIdle()

    viewModel.requestChoose("ana")
    viewModel.state.value.pendingSwitch shouldBe null
    advanceUntilIdle()

    verify(exactly = 1) { navigator.setRoot(Destination.BookOverview) }
  }

  @Test
  fun `load error is retryable`() = scope.runTest {
    coEvery { directory.list("src1") } throws IOException("boom")
    val viewModel = viewModel(Origin.Default)
    advanceUntilIdle()

    viewModel.state.value.error shouldBe true
    viewModel.state.value.loading shouldBe false

    coEvery { directory.list("src1") } returns listOf("ana")
    viewModel.load()
    advanceUntilIdle()

    viewModel.state.value.error shouldBe false
    viewModel.state.value.profiles shouldContainExactly listOf("ana")
  }
}
