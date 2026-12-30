package voice.features.bookOverview.overview

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.common.RetainedViewModel
import voice.core.common.comparator.sortedNaturally
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.GridMode
import voice.core.data.ListeningSessionEndReason
import voice.core.data.remote.DownloadState
import voice.core.data.repo.BookContentRepo
import voice.core.data.repo.BookRepository
import voice.core.data.repo.LibraryOrganisationRepo
import voice.core.data.repo.ListeningSessionRepo
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.repo.internals.dao.RecentBookSearchDao
import voice.core.data.store.BooksPerRowStore
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.GridModeStore
import voice.core.featureflag.ExperimentalPlaybackPersistenceQualifier
import voice.core.featureflag.FeatureFlag
import voice.core.featureflag.FolderPickerInSettingsFeatureFlagQualifier
import voice.core.playback.LivePlaybackState
import voice.core.playback.PlayerController
import voice.core.playback.overlay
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
import voice.features.bookOverview.di.BookOverviewScope
import voice.features.bookOverview.search.BookSearchViewState
import voice.navigation.Destination
import voice.navigation.Navigator
import java.io.File
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

@SingleIn(BookOverviewScope::class)
@Inject
class BookOverviewViewModel(
  private val repo: BookRepository,
  private val mediaScanner: MediaScanTrigger,
  private val playStateManager: PlayStateManager,
  private val playerController: PlayerController,
  @CurrentBookStore
  private val currentBookStoreDataStore: DataStore<BookId?>,
  @GridModeStore
  private val gridModeStore: DataStore<GridMode>,
  @BooksPerRowStore
  private val booksPerRowStore: DataStore<Int>,
  private val navigator: Navigator,
  private val recentBookSearchDao: RecentBookSearchDao,
  private val search: BookSearch,
  private val contentRepo: BookContentRepo,
  private val sessionRepo: ListeningSessionRepo,
  private val deviceHasStoragePermissionBug: DeviceHasStoragePermissionBug,
  @FolderPickerInSettingsFeatureFlagQualifier
  private val folderPickerInSettingsFeatureFlag: FeatureFlag<Boolean>,
  @ExperimentalPlaybackPersistenceQualifier
  private val experimentalPlaybackPersistenceFeatureFlag: FeatureFlag<Boolean>,
  private val organisationRepo: LibraryOrganisationRepo,
  private val remoteBookRepo: RemoteBookRepo,
  private val remoteSourceRepo: RemoteSourceRepo,
  private val remoteLibraryRefresher: RemoteLibraryRefresher,
  private val downloadScheduler: DownloadScheduler,
  private val downloadProgress: DownloadProgressObserver,
  private val coverCache: RemoteCoverCache,
) : RetainedViewModel() {
  private var searchActive by mutableStateOf(false)
  private var query by mutableStateOf("")
  private var isRefreshingRemote by mutableStateOf(false)
  private val _remoteRefreshNotices = MutableSharedFlow<RefreshAllResult>(extraBufferCapacity = 1)
  internal val remoteRefreshNotices: Flow<RefreshAllResult> get() = _remoteRefreshNotices

  /** Bumped when [RemoteCoverCache.ensureAll] added covers the library had not seen yet. */
  private var coversRevision by mutableIntStateOf(0)

  /** Refreshes all configured remote sources via [RemoteLibraryRefresher.refreshAll]. */
  fun refreshRemoteSources() {
    if (isRefreshingRemote) return
    isRefreshingRemote = true
    scope.launch {
      try {
        val result = try {
          remoteLibraryRefresher.refreshAll()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          RefreshAllResult.Error(RefreshResult.Unreachable(e.message ?: e.javaClass.simpleName))
        }
        if (result !is RefreshAllResult.NoSources) {
          coversRevision++
          _remoteRefreshNotices.tryEmit(result)
        }
      } finally {
        isRefreshingRemote = false
      }
    }
  }

  /** Seeks through the whole book from a 0..1 position on the library's mini player. */
  fun seekToBookFraction(fraction: Float) {
    scope.launch {
      val id = currentBookStoreDataStore.data.first() ?: return@launch
      val book = repo.get(id) ?: return@launch
      val total = book.chapters.sumOf { it.duration }
      if (total <= 0) return@launch
      var target = (total * fraction.coerceIn(0f, 1f).toDouble()).toLong()
      for (chapter in book.chapters) {
        if (target < chapter.duration) {
          playerController.setPosition(time = target, id = chapter.id)
          return@launch
        }
        target -= chapter.duration
      }
    }
  }

  fun attach() {
    // Every navigation back to the library re-enters composition and lands here. Skip the full
    // SAF re-walk when a scan completed recently; folder changes and restores scan explicitly.
    mediaScanner.scan(skipIfCompletedWithin = ENTRY_SCAN_COOLDOWN)
    // The covers of server books live in the app cache: refill what the system evicted, off the main thread, and
    // let each card redraw as its artwork lands instead of waiting for the whole library.
    scope.launch {
      coverCache.ensureAll { coversRevision++ }
    }
  }

  @Composable
  internal fun state(): BookOverviewViewState {
    val playState = remember { playStateManager.flow }
      .collectAsState(initial = PlayStateManager.PlayState.Paused).value
    val hasStoragePermissionBug = remember { deviceHasStoragePermissionBug.hasBug }
      .collectAsState().value
    val books = remember { repo.flow() }
      .collectAsState(initial = null).value
    val finishedAt = remember {
      sessionRepo.allSessions().map { sessions ->
        sessions
          .filter { it.endReason == ListeningSessionEndReason.EndOfBook.id }
          .groupBy({ it.bookId }, { it.endedAt })
          .mapValues { (_, endings) -> endings.max() }
      }
    }.collectAsState(initial = emptyMap()).value
    val currentBookId = remember { currentBookStoreDataStore.data }
      .collectAsState(initial = null).value
    val scannerActive = remember { mediaScanner.scannerActive }
      .collectAsState(initial = false).value
    val gridMode = remember { gridModeStore.data }
      .collectAsState(initial = null).value
    val booksPerRow = remember { booksPerRowStore.data }.collectAsState(initial = null).value?.coerceIn(2, 3)
    val organisation = remember { organisationRepo.flow() }.collectAsState(initial = null).value
    val remoteBooks = remember { remoteBookRepo.flow() }.collectAsState(initial = emptyList()).value
    val remoteSources = remember { remoteSourceRepo.flow() }.collectAsState(initial = emptyList()).value
    val progress = remember { downloadProgress.flow() }.collectAsState(initial = emptyMap()).value
    val experimentalPlaybackPersistence = remember {
      experimentalPlaybackPersistenceFeatureFlag.flow.map { it.value }
    }.collectAsState(initial = null).value == true
    // The artwork cached for a book that is still on a server; the existence check is I/O, so never in composition.
    val remoteCovers by produceState(initialValue = emptyMap<Pair<String, String>, File>(), remoteBooks, coversRevision) {
      value = withContext(Dispatchers.IO) {
        remoteBooks.mapNotNull { book ->
          coverCache.fileFor(book)?.let { (book.sourceId to book.relativePath) to it }
        }.toMap()
      }
    }
    // Show the saved layout on the first populated frame, without a two-to-three-column shuffle.
    if (gridMode == null || books == null || booksPerRow == null || organisation == null) return BookOverviewViewState.Loading
    val noBooks = !scannerActive && books.isEmpty() && remoteBooks.isEmpty()
    // what the server has and this phone doesn't: cloud cards among the books not started
    val cloudItems = remoteBooks
      .filter { it.state != DownloadState.Downloaded }
      .sortedBy { it.displayName.lowercase() }
      .map { remote ->
        val key = remote.sourceId to remote.relativePath
        remote.toItemViewState(progress[key]?.fraction, remoteCovers[key])
      }

    val layoutMode = when (gridMode) {
      GridMode.LIST -> BookOverviewLayoutMode.List
      GridMode.GRID -> BookOverviewLayoutMode.Grid
      GridMode.BOOKS -> BookOverviewLayoutMode.Books
      GridMode.FOLLOW_DEVICE -> BookOverviewLayoutMode.Books
    }

    val bookSearchViewState = bookSearchViewState(layoutMode, booksPerRow)
    val livePlaybackState: State<LivePlaybackState?> = if (experimentalPlaybackPersistence && currentBookId != null) {
      remember(currentBookId) {
        playerController.livePlaybackStateFlow(currentBookId)
      }.collectAsState(null)
    } else {
      remember { mutableStateOf(null) }
    }

    return BookOverviewViewState(
      layoutMode = layoutMode,
      booksPerRow = booksPerRow,
      organisation = organisation,
      books = books
        .groupBy {
          it.category
        }
        .mapValues { (category, books) ->
          books
            .sortedWith(category.comparator)
            .associate { book ->
              book.id to key(book.id) {
                book.itemViewState(
                  currentBookId = currentBookId,
                  finishedAt = finishedAt[book.id],
                  livePlaybackState = { livePlaybackState.value },
                )
              }
            }
        }
        .let { byCategory ->
          if (cloudItems.isEmpty()) {
            byCategory
          } else {
            val cloud = cloudItems.associate { item -> item.id to key(item.id) { rememberUpdatedState(item) } }
            byCategory + (BookOverviewCategory.NOT_STARTED to byCategory[BookOverviewCategory.NOT_STARTED].orEmpty() + cloud)
          }
        }
        .toSortedMap(),
      playButtonState = if (playState == PlayStateManager.PlayState.Playing) {
        BookOverviewViewState.PlayButtonState.Playing
      } else {
        BookOverviewViewState.PlayButtonState.Paused
      }.takeIf { currentBookId != null },
      showAddBookHint = if (hasStoragePermissionBug) {
        false
      } else {
        noBooks
      },
      showSearchIcon = books.isNotEmpty(),
      isLoading = scannerActive,
      searchActive = searchActive,
      searchViewState = bookSearchViewState,
      showStoragePermissionBugCard = hasStoragePermissionBug,
      showFolderPickerIcon = !folderPickerInSettingsFeatureFlag.get(),
      hasRemoteSources = remoteSources.isNotEmpty(),
      isRefreshingRemote = isRefreshingRemote,
    )
  }

  @Composable
  private fun bookSearchViewState(
    layoutMode: BookOverviewLayoutMode,
    booksPerRow: Int,
  ): BookSearchViewState {
    return if (searchActive) {
      val recentBookSearch = remember {
        recentBookSearchDao.recentBookSearches()
      }.collectAsState(initial = emptyList()).value.reversed()
      var loadedSearch by remember {
        mutableStateOf<LoadedSearch?>(null)
      }
      LaunchedEffect(query) {
        if (query.isBlank()) {
          loadedSearch = null
          return@LaunchedEffect
        }
        val books = search.search(query).map { it.toItemViewState() }
        loadedSearch = LoadedSearch(query = query, books = books)
      }
      val suggestedAuthors: List<String> by produceState(initialValue = emptyList()) {
        value = contentRepo.all()
          .filter { it.isActive }
          .mapNotNull { it.author }
          .toSet()
          .sortedNaturally()
      }

      val currentSearch = loadedSearch?.takeIf { it.query == query }
      val bookSearchViewState = if (query.isNotBlank()) {
        BookSearchViewState.SearchResults(
          query = query,
          books = currentSearch?.books.orEmpty(),
          layoutMode = layoutMode,
          booksPerRow = booksPerRow,
          isLoading = currentSearch == null,
        )
      } else {
        BookSearchViewState.EmptySearch(
          recentQueries = recentBookSearch,
          suggestedAuthors = suggestedAuthors,
          query = query,
        )
      }
      bookSearchViewState
    } else {
      BookSearchViewState.EmptySearch(
        recentQueries = emptyList(),
        suggestedAuthors = emptyList(),
        query = query,
      )
    }
  }

  fun onSettingsClick() {
    navigator.goTo(Destination.Settings)
  }

  fun setView(mode: GridMode) {
    scope.launch { gridModeStore.updateData { mode } }
  }
  fun setBooksPerRow(count: Int) {
    scope.launch { booksPerRowStore.updateData { count.coerceIn(2, 3) } }
  }

  fun onBookClick(id: BookId) {
    val remote = id.remoteItemKey()
    if (remote == null) {
      navigator.goTo(Destination.Playback(id))
      return
    }
    scope.launch {
      val (sourceId, relativePath) = remote
      val book = remoteBookRepo.get(sourceId, relativePath) ?: return@launch
      when (book.state) {
        DownloadState.NotDownloaded, DownloadState.Failed -> downloadScheduler.enqueue(sourceId, relativePath)
        DownloadState.Queued, DownloadState.Downloading -> downloadScheduler.cancel(sourceId, relativePath)
        DownloadState.Downloaded -> book.bookId?.let { navigator.goTo(Destination.Playback(it)) }
      }
    }
  }

  fun onBookFolderClick() {
    navigator.goTo(Destination.FolderPicker)
  }

  fun onSearchActiveChange(active: Boolean) {
    if (active && !searchActive) {
      query = ""
    }
    this.searchActive = active
  }

  fun onSearchQueryChange(query: String) {
    this.query = query
  }

  fun onSearchBookClick(id: BookId) {
    val query = query.trim()
    if (query.isNotBlank()) {
      scope.launch {
        recentBookSearchDao.add(query)
      }
    }
    searchActive = false
    navigator.goTo(Destination.Playback(id))
  }

  fun playPause() {
    playerController.playPause()
  }

  fun onPermissionBugCardClick() {
    if (Build.VERSION.SDK_INT >= 30) {
      navigator.goTo(
        Destination.Activity(
          Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData("package:com.android.externalstorage".toUri()),
        ),
      )
    }
  }
}

@Composable
private fun Book.itemViewState(
  currentBookId: BookId?,
  finishedAt: Instant?,
  livePlaybackState: () -> LivePlaybackState?,
): State<BookOverviewItemViewState> {
  if (id != currentBookId) {
    return rememberUpdatedState(toItemViewState(finishedAt))
  }
  // Keep the State object itself stable across 1 Hz progress updates: only the derived value changes,
  // so the library map identity (and the sections built from it) does not churn every second.
  val latestBook by rememberUpdatedState(this)
  val latestFinishedAt by rememberUpdatedState(finishedAt)
  val currentPlaybackState by rememberUpdatedState(livePlaybackState)
  return remember(id, currentBookId) {
    derivedStateOf {
      val livePlayback = currentPlaybackState()
      val book = if (livePlayback != null) {
        latestBook.overlay(livePlayback)
      } else {
        latestBook
      }
      book.toItemViewState(latestFinishedAt)
    }
  }
}

// How stale the library may get before re-entering the overview triggers another automatic scan.
private val ENTRY_SCAN_COOLDOWN = 5.minutes

private data class LoadedSearch(
  val query: String,
  val books: List<BookOverviewItemViewState>,
)
