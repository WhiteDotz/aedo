package voice.features.bookOverview.overview

import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import app.cash.turbine.test
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import voice.core.data.Book
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.GridMode
import voice.core.data.LibraryOrganisation
import voice.core.data.repo.BookContentRepo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.ListeningSessionRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.repo.internals.dao.RecentBookSearchDao
import voice.core.featureflag.MemoryFeatureFlag
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.remote.RefreshAllResult
import voice.core.remote.RemoteCoverCache
import voice.core.remote.RemoteLibraryRefresher
import voice.core.scanner.DeviceHasStoragePermissionBug
import voice.core.scanner.MediaScanTrigger
import voice.core.search.BookSearch
import voice.features.bookOverview.book
import voice.features.bookOverview.search.BookSearchViewState
import voice.navigation.Navigator

class BookOverviewSearchTest {

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `query shows loading until search resolves and exposes empty results`() = runTest {
    val gate = CompletableDeferred<Unit>()
    val dune = book(name = "Dune", author = "Frank Herbert", time = 0)
    val search = mockk<BookSearch> {
      coEvery { search("zzz") } coAnswers {
        gate.await()
        emptyList()
      }
      coEvery { search("dune") } returns listOf(dune)
    }
    val viewModel = viewModel(
      search = search,
      recentSearches = listOf("dune"),
      contents = listOf(dune.content),
    )

    backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.state() }.test {
      var state = awaitItem()
      while (state == BookOverviewViewState.Loading) state = awaitItem()
      state.showAddBookHint shouldBe true

      viewModel.onSearchActiveChange(true)
      state = awaitItem()
      while (!state.searchActive) state = awaitItem()
      var empty = state.searchViewState as? BookSearchViewState.EmptySearch
      while (empty == null || empty.suggestedAuthors.isEmpty() || empty.recentQueries.isEmpty()) {
        state = awaitItem()
        empty = state.searchViewState as? BookSearchViewState.EmptySearch
      }
      val loadedEmpty = requireNotNull(empty)
      loadedEmpty.recentQueries shouldBe listOf("dune")
      loadedEmpty.suggestedAuthors shouldBe listOf("Frank Herbert")

      viewModel.onSearchQueryChange("zzz")
      while (true) {
        state = awaitItem()
        val results = state.searchViewState as? BookSearchViewState.SearchResults ?: continue
        if (results.query == "zzz") break
      }
      val pending = state.searchViewState as BookSearchViewState.SearchResults
      pending.isLoading shouldBe true
      pending.books shouldBe emptyList()

      gate.complete(Unit)
      while (true) {
        state = awaitItem()
        val results = state.searchViewState as? BookSearchViewState.SearchResults ?: continue
        if (results.query == "zzz" && !results.isLoading) break
      }
      val noResults = state.searchViewState as BookSearchViewState.SearchResults
      noResults.query shouldBe "zzz"
      noResults.books shouldBe emptyList()
      noResults.isLoading shouldBe false

      viewModel.onSearchQueryChange("dune")
      while (true) {
        state = awaitItem()
        val results = state.searchViewState as? BookSearchViewState.SearchResults ?: continue
        if (results.query == "dune" && !results.isLoading) break
      }
      val found = state.searchViewState as BookSearchViewState.SearchResults
      found.books.map { it.name } shouldBe listOf("Dune")
    }
  }

  private fun viewModel(
    search: BookSearch,
    recentSearches: List<String> = emptyList(),
    contents: List<BookContent> = emptyList(),
  ): BookOverviewViewModel {
    return BookOverviewViewModel(
      repo = mockk<BookRepository> { every { flow() } returns MutableStateFlow(emptyList<Book>()) },
      mediaScanner = mockk<MediaScanTrigger> {
        every { scannerActive } returns MutableStateFlow(false)
        every { scan(any()) } just runs
      },
      playStateManager = PlayStateManager(),
      playerController = mockk<PlayerController>(),
      currentBookStoreDataStore = SearchMemoryStore<BookId?>(null),
      gridModeStore = SearchMemoryStore(GridMode.GRID),
      booksPerRowStore = SearchMemoryStore(2),
      navigator = mockk<Navigator>(),
      recentBookSearchDao = mockk<RecentBookSearchDao> {
        every { recentBookSearches() } returns MutableStateFlow(recentSearches)
      },
      search = search,
      contentRepo = mockk<BookContentRepo> { coEvery { all() } returns contents },
      sessionRepo = mockk<ListeningSessionRepo> { every { allSessions() } returns MutableStateFlow(emptyList()) },
      deviceHasStoragePermissionBug = mockk<DeviceHasStoragePermissionBug> {
        every { hasBug } returns MutableStateFlow(false)
      },
      folderPickerInSettingsFeatureFlag = MemoryFeatureFlag(false),
      experimentalPlaybackPersistenceFeatureFlag = MemoryFeatureFlag(false),
      organisationRepo = mockk { every { flow() } returns MutableStateFlow(LibraryOrganisation()) },
      remoteBookRepo = mockk { every { flow() } returns MutableStateFlow(emptyList()) },
      remoteSourceRepo = mockk<RemoteSourceRepo> { every { flow() } returns MutableStateFlow(emptyList()) },
      remoteLibraryRefresher = mockk<RemoteLibraryRefresher> { coEvery { refreshAll() } returns RefreshAllResult.NoSources },
      downloadScheduler = mockk(),
      downloadProgress = mockk { every { flow() } returns flowOf(emptyMap()) },
      coverCache = mockk<RemoteCoverCache> { every { fileFor(any()) } returns null },
    )
  }
}

private class SearchMemoryStore<T>(initial: T) : androidx.datastore.core.DataStore<T> {
  private val value = MutableStateFlow(initial)
  override val data: kotlinx.coroutines.flow.Flow<T> get() = value
  override suspend fun updateData(transform: suspend (t: T) -> T): T = value.updateAndGet { transform(it) }
}
