package voice.features.remoteLibrary

import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.common.DispatcherProvider
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.RefreshResult
import voice.core.remote.RemoteCredentials
import voice.core.remote.RemoteLibraryRefresher
import voice.core.remote.webdav.ProbeResult
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import voice.features.remoteLibrary.addSource.AddRemoteSourceViewModel
import voice.features.remoteLibrary.addSource.RemoteUrlError
import voice.navigation.Destination
import voice.navigation.Navigator
import voice.navigation.Origin

class AddRemoteSourceViewModelTest {

  private val scope = TestScope()
  private val dispatcher = StandardTestDispatcher(scope.testScheduler)
  private val client = mockk<WebDavClient>()
  private val sources = mockk<RemoteSourceRepo>(relaxUnitFun = true)
  private val credentials = mockk<RemoteCredentials>(relaxUnitFun = true)
  private val refresher = mockk<RemoteLibraryRefresher> { coEvery { refresh(any()) } returns RefreshResult.Ok(18) }
  private val navigator = mockk<Navigator> { every { goTo(any()) } just runs }

  private fun viewModel(origin: Origin = Origin.Onboarding) = AddRemoteSourceViewModel(
    client = client,
    sources = sources,
    credentials = credentials,
    refresher = refresher,
    navigator = navigator,
    origin = origin,
    dispatcherProvider = DispatcherProvider(main = dispatcher, io = dispatcher, mainImmediate = dispatcher),
  )

  @Test
  fun `public plain http is rejected before probing`() = scope.runTest {
    val viewModel = viewModel()
    viewModel.onUrlChange("http://books.example.com/dav")

    viewModel.probe()
    advanceUntilIdle()

    viewModel.state.value.urlError shouldBe RemoteUrlError.InsecureHttp
    viewModel.state.value.probe shouldBe null
    coVerify(exactly = 0) { client.probe(any(), any()) }
  }

  @Test
  fun `credentials embedded in the address are rejected`() = scope.runTest {
    val viewModel = viewModel()
    viewModel.onUrlChange("https://casa:pw@books.example.com/dav")

    viewModel.probe()
    advanceUntilIdle()

    viewModel.state.value.urlError shouldBe RemoteUrlError.CredentialsInUrl
    coVerify(exactly = 0) { client.probe(any(), any()) }
  }

  @Test
  fun `scheme-less public host is probed over https`() = scope.runTest {
    coEvery { client.probe(any(), any()) } returns ProbeResult.Ok(entries = 3)
    val viewModel = viewModel()
    viewModel.onUrlChange("books.example.com/dav")

    viewModel.probe()
    advanceUntilIdle()

    coVerify { client.probe(match { it.toString() == "https://books.example.com/dav/audiolibros/" }, null) }
  }

  @Test
  fun `save is disabled until the probe is ok`() = scope.runTest {
    coEvery { client.probe(any(), any()) } returns ProbeResult.Ok(entries = 18)
    val viewModel = viewModel()
    viewModel.onUrlChange("100.123.45.30:5010")
    viewModel.onUsernameChange("casa")
    viewModel.onPasswordChange("pw")
    viewModel.state.value.canSave.shouldBeFalse()

    viewModel.probe()
    advanceUntilIdle()

    viewModel.state.value.probe shouldBe ProbeResult.Ok(entries = 18)
    viewModel.state.value.canSave.shouldBeTrue()
    coVerify { client.probe(match { it.toString() == "http://100.123.45.30:5010/audiolibros/" }, WebDavCredentials("casa", "pw")).let { } }
  }

  @Test
  fun `an unauthorized probe keeps save disabled`() = scope.runTest {
    coEvery { client.probe(any(), any()) } returns ProbeResult.Unauthorized
    val viewModel = viewModel()
    viewModel.onUrlChange("http://h:5010/")

    viewModel.probe()
    advanceUntilIdle()

    viewModel.state.value.probe shouldBe ProbeResult.Unauthorized
    viewModel.state.value.canSave.shouldBeFalse()
  }

  @Test
  fun `save stores the source and credentials, refreshes, then opens the profile picker`() = scope.runTest {
    coEvery { client.probe(any(), any()) } returns ProbeResult.Ok(entries = 18)
    val viewModel = viewModel(Origin.Onboarding)
    viewModel.onUrlChange("http://h:5010")
    viewModel.onUsernameChange("casa")
    viewModel.onPasswordChange("pw")
    viewModel.probe()
    advanceUntilIdle()

    viewModel.save()
    advanceUntilIdle()

    val saved = slot<RemoteSource>()
    coVerify { sources.put(capture(saved)) }
    saved.captured.baseUrl shouldBe "http://h:5010/"
    saved.captured.username shouldBe "casa"
    saved.captured.label shouldBe "h"
    coVerify { credentials.set(saved.captured.id, "casa", "pw") }
    coVerify { refresher.refresh(saved.captured.id) }
    verify { navigator.goTo(Destination.ProfilePicker(saved.captured.id, Origin.Onboarding)) }
  }
}
