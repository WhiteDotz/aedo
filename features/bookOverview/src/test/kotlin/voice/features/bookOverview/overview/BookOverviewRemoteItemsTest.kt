package voice.features.bookOverview.overview

import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import app.cash.turbine.test
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test
import voice.core.data.BookId
import voice.core.data.GridMode
import voice.core.data.LibraryOrganisation
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.BookContentRepo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.ListeningSessionRepo
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.repo.internals.dao.RecentBookSearchDao
import voice.core.featureflag.MemoryFeatureFlag
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.remote.RefreshAllResult
import voice.core.remote.RefreshResult
import voice.core.remote.RemoteCoverCache
import voice.core.remote.RemoteLibraryRefresher
import voice.core.remote.download.DownloadProgressObserver
import voice.core.remote.download.DownloadScheduler
import voice.core.scanner.DeviceHasStoragePermissionBug
import voice.core.scanner.MediaScanTrigger
import voice.core.search.BookSearch
import voice.features.bookOverview.book
import voice.navigation.Navigator
import java.time.Instant

class BookOverviewRemoteItemsTest {

  private val localBook = book(name = "Local", time = 0)
  private val remoteA = RemoteBook(
    sourceId = "src1",
    relativePath = "El túnel [B0DNNQXDDM]",
    displayName = "El túnel",
    files = listOf(RemoteFile("El túnel [B0DNNQXDDM].m4b", 10, null)),
    coverPath = null,
    seenAt = Instant.EPOCH,
  )
  private val remoteB = remoteA.copy(relativePath = "B", displayName = "B", state = DownloadState.Downloaded, bookId = localBook.id)
  private val remoteBooks = MutableStateFlow(listOf(remoteA, remoteB))
  private val remoteSources = MutableStateFlow(
    listOf(
      RemoteSource(
        id = "src1",
        label = "hp",
        baseUrl = "http://hp:5010/",
        username = "casa",
        addedAt = Instant.EPOCH,
      ),
    ),
  )
  private val refresher = mockk<RemoteLibraryRefresher> {
    coEvery { refreshAll() } returns RefreshAllResult.Ok(books = 2)
  }
  private val scheduler = mockk<DownloadScheduler>(relaxUnitFun = true)
  private val navigator = mockk<Navigator>()

  @After
  fun tearDown() = Dispatchers.resetMain()

  private fun viewModel() = BookOverviewViewModel(
    repo = mockk<BookRepository> { every { flow() } returns MutableStateFlow(listOf(localBook)) },
    mediaScanner = mockk<MediaScanTrigger> {
      every { scannerActive } returns MutableStateFlow(false)
      every { scan(any()) } just runs
    },
    playStateManager = PlayStateManager(),
    playerController = mockk<PlayerController>(),
    currentBookStoreDataStore = MemoryStore(null),
    gridModeStore = MemoryStore(GridMode.GRID),
    booksPerRowStore = MemoryStore(2),
    navigator = navigator,
    recentBookSearchDao = mockk<RecentBookSearchDao> { every { recentBookSearches() } returns MutableStateFlow(emptyList()) },
    search = mockk<BookSearch> { coEvery { search(any()) } returns emptyList() },
    contentRepo = mockk<BookContentRepo>(),
    sessionRepo = mockk<ListeningSessionRepo> { every { allSessions() } returns MutableStateFlow(emptyList()) },
    deviceHasStoragePermissionBug = mockk<DeviceHasStoragePermissionBug> { every { hasBug } returns MutableStateFlow(false) },
    folderPickerInSettingsFeatureFlag = MemoryFeatureFlag(false),
    experimentalPlaybackPersistenceFeatureFlag = MemoryFeatureFlag(false),
    organisationRepo = mockk { every { flow() } returns MutableStateFlow(LibraryOrganisation()) },
    remoteBookRepo = mockk<RemoteBookRepo> {
      every { flow() } returns remoteBooks
      coEvery { get("src1", remoteA.relativePath) } returns remoteA
    },
    remoteSourceRepo = mockk<RemoteSourceRepo> {
      every { flow() } returns remoteSources
    },
    remoteLibraryRefresher = refresher,
    downloadScheduler = scheduler,
    downloadProgress = mockk<DownloadProgressObserver> { every { flow() } returns flowOf(emptyMap()) },
    coverCache = mockk<RemoteCoverCache> { every { fileFor(any()) } returns null },
  )

  @Test
  fun `remote books not downloaded appear as cloud items and downloaded ones do not duplicate`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel().state() }.test {
      var state = awaitItem()
      while (state.books.isEmpty()) state = awaitItem()

      val notStarted = state.books.getValue(BookOverviewCategory.NOT_STARTED)
      val cloudId = remoteBookId("src1", remoteA.relativePath)
      notStarted.keys shouldContain cloudId
      val cloud = notStarted.getValue(cloudId).value
      cloud.name shouldBe "El túnel"
      cloud.remote?.state shouldBe DownloadState.NotDownloaded
      notStarted.keys shouldNotContain remoteBookId("src1", "B")
      state.books.values.flatMap { it.keys }.count { it == localBook.id } shouldBe 1
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `tapping a cloud item enqueues its download instead of opening a player`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val viewModel = viewModel()

    viewModel.onBookClick(remoteBookId("src1", remoteA.relativePath))
    advanceUntilIdle()

    coVerify(exactly = 1) { scheduler.enqueue("src1", remoteA.relativePath) }
  }

  @Test
  fun `a remote id round trips through its book id`() {
    val id = remoteBookId("src1", "El túnel [B0DNNQXDDM]")
    id.isRemoteItem() shouldBe true
    id.remoteItemKey() shouldBe ("src1" to "El túnel [B0DNNQXDDM]")
    BookId(localBook.id.value).isRemoteItem() shouldBe false
  }

  @Test
  fun `hasRemoteSources reflects whether any remote source is configured`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    remoteSources.value = emptyList()
    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel().state() }.test {
      var state = awaitItem()
      while (state == BookOverviewViewState.Loading) state = awaitItem()
      state.hasRemoteSources shouldBe false

      remoteSources.value = listOf(
        RemoteSource(id = "src1", label = "hp", baseUrl = "http://hp:5010/", username = "casa", addedAt = Instant.EPOCH),
      )
      awaitItem().hasRemoteSources shouldBe true
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `refreshRemoteSources uses RemoteLibraryRefresher and emits book count notice`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val viewModel = viewModel()
    viewModel.remoteRefreshNotices.test {
      viewModel.refreshRemoteSources()
      advanceUntilIdle()

      coVerify(exactly = 1) { refresher.refreshAll().let { } }
      awaitItem() shouldBe RefreshAllResult.Ok(books = 2)
    }
  }

  @Test
  fun `refreshRemoteSources emits no notice when no remote sources are configured`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    coEvery { refresher.refreshAll() } returns RefreshAllResult.NoSources
    val viewModel = viewModel()
    viewModel.remoteRefreshNotices.test {
      viewModel.refreshRemoteSources()
      advanceUntilIdle()

      expectNoEvents()
    }
  }

  @Test
  fun `refreshRemoteSources reports failure and stops refreshing`() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val failure = RefreshAllResult.Error(RefreshResult.Unreachable("timeout"))
    coEvery { refresher.refreshAll() } returns failure
    val viewModel = viewModel()
    viewModel.remoteRefreshNotices.test {
      viewModel.refreshRemoteSources()
      advanceUntilIdle()

      awaitItem() shouldBe failure
    }
  }
}

private class MemoryStore<T>(initial: T) : androidx.datastore.core.DataStore<T> {
  private val value = MutableStateFlow(initial)
  override val data: kotlinx.coroutines.flow.Flow<T> get() = value
  override suspend fun updateData(transform: suspend (t: T) -> T): T = value.updateAndGet { transform(it) }
}
