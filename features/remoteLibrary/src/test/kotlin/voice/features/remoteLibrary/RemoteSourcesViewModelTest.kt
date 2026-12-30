package voice.features.remoteLibrary

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.foldersync.FolderSync
import voice.core.remote.RefreshResult
import voice.core.remote.RemoteCredentials
import voice.core.remote.RemoteLibraryRefresher
import voice.core.remote.download.DownloadScheduler
import voice.features.remoteLibrary.sources.RemoteSourcesNotice
import voice.features.remoteLibrary.sources.RemoteSourcesViewModel
import voice.features.remoteLibrary.sources.SourceRefreshState
import voice.navigation.Navigator
import java.time.Instant

class RemoteSourcesViewModelTest {

  private val scope = TestScope()
  private val dispatcher = StandardTestDispatcher(scope.testScheduler)
  private val source = RemoteSource(
    id = "src1",
    label = "hp",
    baseUrl = "http://hp:5010/",
    username = "casa",
    addedAt = Instant.EPOCH,
  )
  private val sources = mockk<RemoteSourceRepo>(relaxUnitFun = true) {
    every { flow() } returns flowOf(listOf(source))
  }
  private val credentials = mockk<RemoteCredentials>(relaxUnitFun = true)
  private val refresher = mockk<RemoteLibraryRefresher>()
  private val scheduler = mockk<DownloadScheduler>(relaxUnitFun = true)
  private val folderSync = mockk<FolderSync>(relaxUnitFun = true) {
    every { status } returns MutableStateFlow(emptyMap())
  }
  private val navigator = mockk<Navigator>(relaxUnitFun = true)

  private fun viewModel() = RemoteSourcesViewModel(
    sources = sources,
    credentials = credentials,
    refresher = refresher,
    scheduler = scheduler,
    folderSync = folderSync,
    profileStore = MemoryDataStore(null),
    onlyUnmeteredStore = MemoryDataStore(true),
    navigator = navigator,
    dispatcherProvider = DispatcherProvider(main = dispatcher, io = dispatcher, mainImmediate = dispatcher),
  )

  @Test
  fun `refresh starts idle, shows refreshing while running, and finishes with book count`() = scope.runTest {
    val deferred = CompletableDeferred<RefreshResult>()
    coEvery { refresher.refresh("src1") } coAnswers { deferred.await() }
    val vm = viewModel()

    (vm.refreshStates.value["src1"] ?: SourceRefreshState.Idle) shouldBe SourceRefreshState.Idle
    vm.notice.value.shouldBeNull()

    vm.refresh("src1")
    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Refreshing

    // A second tap while refreshing is ignored instead of launching a duplicate crawl.
    vm.refresh("src1")
    deferred.complete(RefreshResult.Ok(books = 14))
    advanceUntilIdle()

    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Done(books = 14)
    vm.notice.value shouldBe RemoteSourcesNotice.Refreshed(books = 14)
    coVerify(exactly = 1) { refresher.refresh("src1") }
  }

  @Test
  fun `unreachable refresh clears spinner and reports the error`() = scope.runTest {
    val failure = RefreshResult.Unreachable("timeout")
    coEvery { refresher.refresh("src1") } returns failure
    val vm = viewModel()

    vm.refresh("src1")
    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Refreshing

    advanceUntilIdle()

    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Error(failure)
    vm.notice.value shouldBe RemoteSourcesNotice.RefreshFailed(failure)
  }

  @Test
  fun `unauthorized refresh clears spinner and reports unauthorized error`() = scope.runTest {
    coEvery { refresher.refresh("src1") } returns RefreshResult.Unauthorized
    val vm = viewModel()

    vm.refresh("src1")
    advanceUntilIdle()

    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Error(RefreshResult.Unauthorized)
    vm.notice.value shouldBe RemoteSourcesNotice.RefreshFailed(RefreshResult.Unauthorized)
  }

  @Test
  fun `unexpected exception during refresh clears spinner and reports error`() = scope.runTest {
    coEvery { refresher.refresh("src1") } throws IllegalStateException("boom")
    val vm = viewModel()

    vm.refresh("src1")
    advanceUntilIdle()

    val expected = RefreshResult.Unreachable("boom")
    vm.refreshStates.value["src1"] shouldBe SourceRefreshState.Error(expected)
    vm.notice.value shouldBe RemoteSourcesNotice.RefreshFailed(expected)
  }

  @Test
  fun `deleting a source stays disabled until credentials and catalog are removed`() = scope.runTest {
    val gate = CompletableDeferred<Unit>()
    coEvery { credentials.clear("src1") } coAnswers { gate.await() }
    val vm = viewModel()

    vm.delete("src1")
    vm.delete("src1")
    vm.deleting.value shouldBe setOf("src1")
    coVerify(exactly = 0) { sources.delete("src1") }

    gate.complete(Unit)
    advanceUntilIdle()

    coVerify(exactly = 1) { credentials.clear("src1") }
    coVerify(exactly = 1) { sources.delete("src1") }
    vm.deleting.value shouldBe emptySet()
  }
}
