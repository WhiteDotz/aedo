package voice.core.foldersync

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import voice.core.common.DispatcherProvider
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.Bookmark
import voice.core.data.ChapterId
import voice.core.data.ListeningEventType
import voice.core.data.ListeningSession
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.FolderType
import voice.core.data.repo.BookRepository
import voice.core.data.repo.BookmarkRepo
import voice.core.data.repo.ListeningSessionRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.store.CurrentBookStore
import voice.core.data.store.DeviceLabelStore
import voice.core.data.store.ProfileStore
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Takes the listener's place, speed, names and bookmarks to their other devices without a server. Each device writes
 * what it knows into a file in the library folders, which the listener syncs with a tool of their own, and takes over
 * what changed later in the files of the other devices.
 */
@SingleIn(AppScope::class)
@Inject
public class FolderSync internal constructor(
  private val context: Context,
  private val syncStore: SyncStore,
  private val audiobookFolders: AudiobookFolders,
  private val bookRepository: BookRepository,
  private val bookmarkRepo: BookmarkRepo,
  private val playerController: PlayerController,
  private val playStateManager: PlayStateManager,
  private val mediaScanTrigger: MediaScanTrigger,
  private val remoteSources: RemoteSourceRepo,
  private val listeningSessionRepo: ListeningSessionRepo,
  @CurrentBookStore
  private val currentBookStore: DataStore<BookId?>,
  @ProfileStore
  private val profileStore: DataStore<String?>,
  @DeviceLabelStore
  private val deviceLabelStore: DataStore<String>,
  private val clock: Clock,
  dispatcherProvider: DispatcherProvider,
) {

  private val _status = MutableStateFlow<Map<SyncScope, SyncStatus>>(emptyMap())

  /** Per scope: last success, last error, and whether a write is still owed. */
  public val status: StateFlow<Map<SyncScope, SyncStatus>> = _status.asStateFlow()

  private val _pending = MutableStateFlow<PendingTakeOver?>(null)

  /** A place from another device waiting for the listener to come back to the current book. */
  public val pending: StateFlow<PendingTakeOver?> = _pending.asStateFlow()

  private val scope = CoroutineScope(
    SupervisorJob() + dispatcherProvider.io +
      CoroutineExceptionHandler { _, e -> Logger.w(e, "Sync failed") },
  )

  // two syncs at once could both move the same book and add the jump to its history twice
  private val lock = Mutex()
  private var started = false
  private val backoff = mutableMapOf<SyncScope, BackoffState>()

  /** Test seam and single source for connectivity checks; remote scopes are skipped without a validated network. */
  internal var networkGate: SyncNetworkGate = AndroidSyncNetworkGate(context)

  internal val ownFileName by lazy { "sync-${deviceId()}.json" }

  internal fun start() {
    if (started) return
    started = true
    scope.launch { syncChanges() }
  }

  public fun requestSync() {
    scope.launch { sync() }
  }

  @OptIn(FlowPreview::class)
  private suspend fun syncChanges() {
    // while playing, the position changes every few hundred ms, so this syncs once playback stops
    combine(
      listOf(
        audiobookFolders.all(),
        bookRepository.flow(),
        bookmarkRepo.flow(),
        // so a book becomes the current one once the scan is done
        mediaScanTrigger.scannerActive,
        remoteSources.flow(),
        profileStore.data,
        // a session is written right after the pause that changed the position; without this it waits for the next change
        listeningSessionRepo.allSessions(),
      ),
    ) { }
      .debounce(3.seconds)
      .collect { sync() }
  }

  internal suspend fun sync() {
    if (!lock.tryLock()) return
    try {
      syncNow()
    } finally {
      lock.unlock()
    }
  }

  private suspend fun syncNow() {
    val folders = audiobookFolders.all().first()
    val deviceLabel = deviceLabelStore.data.first()
    val folderUris = folders
      .filterKeys { it != FolderType.Downloads }
      .values
      .flatten()
      .map { it.uri }
      .filter { it.scheme != "file" }
    val profile = profileStore.data.first()
    val remoteTargets: List<PendingRemote> = if (profile != null) {
      val roots = folders[FolderType.Downloads].orEmpty().map { it.uri }
      val placesSince = placesSince(profile)
      if (networkGate.isOnline()) {
        remoteSources.all().map { source ->
          PendingRemote(
            scope = SyncScope.Remote(source.id, profile),
            label = "$profile · $deviceLabel",
            placesSince = placesSince,
            roots = roots,
          )
        }
      } else {
        emptyList()
      }
    } else {
      emptyList()
    }
    val folderScopes = folderUris.map { SyncScope.Folder(it) }.filterNot { isBackedOff(it) }
    val remoteScopes = remoteTargets.filterNot { isBackedOff(it.scope) }
    if (folderScopes.isNotEmpty() || remoteScopes.isNotEmpty()) {
      val allBooks = bookRepository.all()
      val bookmarks = bookmarkRepo.flow().first().groupBy { it.chapterId }
      val sessions = listeningSessionRepo.allSessions().first().groupBy { it.bookId }
      folderScopes.forEach { folderScope ->
        // SAF folders keep the exact upstream Voice format (no label), so a folder shared with Voice stays compatible
        syncScope(
          syncScope = folderScope,
          label = null,
          books = allBooks.keyedIn(folderScope.uri),
          bookmarks = bookmarks,
          sessions = sessions,
        )
      }
      remoteScopes.forEach { target ->
        syncScope(
          syncScope = target.scope,
          label = target.label,
          placesSince = target.placesSince,
          books = allBooks.keyedUnder(target.roots),
          bookmarks = bookmarks,
          sessions = sessions,
        )
      }
    }
    val activeScopes: Set<SyncScope> =
      folderUris.map { SyncScope.Folder(it) }.toSet() + remoteTargets.map { it.scope }
    backoff.keys.retainAll(activeScopes)
    // mid-scan, the book played last may not be in the library yet
    if (!mediaScanTrigger.scannerActive.first()) continueBookPlayedLast()
  }

  // the current book isn't synced, so a new phone, or one whose Voice data was cleared, would have nothing to continue
  private suspend fun continueBookPlayedLast() {
    if (currentBookStore.data.first() != null) return
    val book = bookRepository.all()
      .filter { it.content.lastPlayedAt != Instant.EPOCH }
      .maxByOrNull { it.content.lastPlayedAt }
      ?: return
    currentBookStore.updateData { it ?: book.id }
  }

  private suspend fun syncScope(
    syncScope: SyncScope,
    label: String?,
    placesSince: Long = 0,
    books: List<KeyedBook>,
    bookmarks: Map<ChapterId, List<Bookmark>>,
    sessions: Map<BookId, List<ListeningSession>>,
  ) {
    // without a file of its own, the files of the other devices would undo the renames and deletions made here
    if (!syncStore.canWrite(syncScope)) return
    if (books.isEmpty()) return
    // writing without its own file would lose the times in it, so the scope waits for the next sync
    val files = inScope(syncScope) { syncStore.read(syncScope) } ?: return
    val ownFile = files[ownFileName]
    val own = ownFile?.books.orEmpty()
    val now = clock.millis()
    val others = (files - ownFileName).values.map { it.withoutFuturePlaces(now) }
    val synced = books.groupBy(keySelector = { it.key }, valueTransform = { it.book })
      .mapValues { (key, copies) ->
        val mine = copies.toSyncedBook(
          bookmarks,
          sessions,
          deviceId(),
          own[key],
          ownFileExists = ownFile != null,
          now = now,
          placesSince = placesSince,
        )
        val newest = others.mapNotNull { it.books[key] }.fold(mine, SyncedBook::with)
        val winner = others.firstOrNull { newest.place != null && it.books[key]?.place == newest.place }?.label
        // before writing, so if the app stops in between, the next sync sends back what it took, not what it replaced
        takeOver(copies, mine, newest, winner)
        newest.withoutFilesName(copies)
      }
    // books that are missing for now, like on an SD card that's out, keep their entry
    val file = SyncFile(books = (own + synced).filterValues { it != SyncedBook() }, label = label)
    // a scope without a book that was played, renamed or bookmarked gets no file
    if (file != (ownFile ?: SyncFile(emptyMap()))) {
      val written = inScope(syncScope) {
        syncStore.write(syncScope, ownFileName, file)
        true
      }
      if (written != true) return
    }
    mark(syncScope, error = null)
    recordSuccess(syncScope)
  }

  private fun mark(
    syncScope: SyncScope,
    error: String?,
  ) {
    _status.update { statuses ->
      val previous = statuses[syncScope]
      statuses + (
        syncScope to SyncStatus(
          scope = syncScope,
          lastSuccessAt = if (error == null) clock.instant() else previous?.lastSuccessAt,
          lastError = error,
          pending = error != null,
        )
        )
    }
  }

  private suspend fun takeOver(
    copies: List<Book>,
    mine: SyncedBook,
    newest: SyncedBook,
    deviceLabel: String?,
  ) {
    val place = newest.place
    if (place != null && place != mine.place) {
      copies.forEach { takeOver(it.id, place, deviceLabel) }
    }
    val name = newest.name
    if (name != null && name != mine.name) {
      copies.forEach { copy ->
        bookRepository.updateBook(copy.id) { it.withSyncedName(name.value) }
      }
      // back to the files' name: only a re-parse knows it
      if (name.value == null) mediaScanTrigger.scan(forceReParse = true)
    }
    (mine.bookmarks.keys - newest.bookmarks.keys).forEach { bookmarkRepo.deleteBookmark(Bookmark.Id(it)) }
    val book = copies.maxBy { it.content.lastPlayedAt }
    newest.bookmarks.forEach { (id, bookmark) ->
      // saving a bookmark that didn't change would start another sync, and if writing fails, another after that
      if (mine.bookmarks[id]?.copy(changedAt = bookmark.changedAt) == bookmark) return@forEach
      val chapter = book.chapters.getOrNull(bookmark.file) ?: return@forEach
      bookmarkRepo.addBookmark(
        Bookmark(
          bookId = book.id,
          chapterId = chapter.id,
          title = bookmark.title,
          time = bookmark.time.coerceIn(0, chapter.duration),
          addedAt = Instant.ofEpochMilli(bookmark.addedAt),
          setBySleepTimer = false,
          id = Bookmark.Id(id),
          kind = bookmark.kind,
          endTime = bookmark.endTime?.coerceIn(0, chapter.duration),
          note = bookmark.note,
        ),
      )
    }
  }

  internal suspend fun takeOver(
    bookId: BookId,
    remote: SyncedPlace,
    deviceLabel: String? = null,
  ) {
    val book = bookRepository.get(bookId) ?: return
    val isCurrent = currentBookStore.data.first() == bookId
    val position = book.positionFrom(remote, now = clock.millis())
    if (position == null) {
      // played here since: a place parked earlier for this book is stale
      if (isCurrent) _pending.update { if (it?.bookId == bookId) null else it }
      return
    }
    if (isCurrent && playStateManager.playState == PlayStateManager.PlayState.Playing) {
      // what plays here is newer than anything another device wrote
      return
    }
    // the player fails on a speed of 0 or less, and would again every time it loads the book
    val speed = remote.speed.takeIf { it > 0 } ?: book.content.playbackSpeed
    if (isCurrent) {
      // the listener may be looking at it paused; it moves when they open it or press play, with a notice
      Logger.d("Parking a position from another device for the current book")
      _pending.value = PendingTakeOver(
        bookId = bookId,
        from = TakenOverPosition(book.content.currentChapter, book.content.positionInChapter, book.content.lastPlayedAt),
        fromSpeed = book.content.playbackSpeed,
        to = position,
        speed = speed,
        deviceLabel = deviceLabel,
      )
      return
    }
    Logger.d("Taking over a position from another device")
    apply(bookId, position, speed)
  }

  /** Applies the parked place of [bookId], if any, and returns it so the UI can say so and offer undo. */
  public suspend fun applyPending(bookId: BookId): PendingTakeOver? {
    val taken = _pending.value?.takeIf { it.bookId == bookId } ?: return null
    _pending.update { if (it == taken) null else it }
    val content = bookRepository.get(bookId)?.content ?: return null
    // parked a while ago: since then the listener may have played it from the library, a headset or the notification
    val movedHere = content.lastPlayedAt != taken.from.playedAt ||
      content.currentChapter != taken.from.chapterId ||
      content.positionInChapter != taken.from.positionInChapter
    if (movedHere || playStateManager.playState == PlayStateManager.PlayState.Playing) return null
    apply(bookId, taken.to, taken.speed)
    return taken
  }

  /** Back to where this device was, as of now: the other devices will follow. */
  public suspend fun undo(taken: PendingTakeOver) {
    apply(taken.bookId, taken.from.copy(playedAt = clock.instant()), taken.fromSpeed)
    _pending.update { if (it?.bookId == taken.bookId) null else it }
  }

  private suspend fun apply(
    bookId: BookId,
    position: TakenOverPosition,
    speed: Float,
  ) {
    // only the current book can be loaded in the player
    val isCurrent = currentBookStore.data.first() == bookId
    if (isCurrent && playerController.livePlaybackState(bookId) != null) {
      playerController.setPosition(
        time = position.positionInChapter,
        id = position.chapterId,
        tag = ListeningEventType.OtherDevice,
      )
      playerController.setSpeed(speed)
    }
    bookRepository.updateBook(bookId) {
      it.copy(
        currentChapter = position.chapterId,
        positionInChapter = position.positionInChapter,
        lastPlayedAt = position.playedAt,
        playbackSpeed = speed,
      )
    }
  }

  // IOException from the network or the files, SecurityException when the listener took the folder's access away,
  // IllegalArgumentException from a storage provider whose file went away, and whatever else a server or provider
  // throws: all of it is recorded against the scope, none of it may take the process down
  private suspend inline fun <T> inScope(
    syncScope: SyncScope,
    action: () -> T,
  ): T? = try {
    action()
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Logger.w(e, "Could not sync $syncScope")
    mark(syncScope, e.message ?: e.javaClass.simpleName)
    recordFailure(syncScope)
    null
  }

  private fun isBackedOff(syncScope: SyncScope): Boolean {
    val state = backoff[syncScope] ?: return false
    return clock.millis() < state.nextAttemptAt
  }

  private fun recordFailure(syncScope: SyncScope) {
    val failures = (backoff[syncScope]?.failures ?: 0) + 1
    var delayMs = INITIAL_BACKOFF_MS
    repeat((failures - 1).coerceAtMost(MAX_BACKOFF_DOUBLINGS)) {
      delayMs = (delayMs * 2).coerceAtMost(MAX_BACKOFF_MS)
    }
    backoff[syncScope] = BackoffState(failures = failures, nextAttemptAt = clock.millis() + delayMs)
  }

  private fun recordSuccess(syncScope: SyncScope) {
    backoff.remove(syncScope)
  }

  /**
   * Progress made under a previous profile stays there: after a switch, only places played since the switch are
   * exported to the new profile. The profile seen last and the time of the switch live next to the device id.
   */
  private fun placesSince(profile: String): Long {
    val file = File(context.noBackupFilesDir, "folderSyncProfile")
    val lines = file.takeIf { it.exists() }?.readText()?.lines().orEmpty()
    val last = lines.getOrNull(0)?.takeIf { it.isNotEmpty() }
    if (last == profile) return lines.getOrNull(1)?.toLongOrNull() ?: 0L
    val since = if (last == null) 0L else clock.millis()
    file.writeText("$profile\n$since")
    return since
  }

  // not backed up, so a phone restored from a backup counts as another device
  private fun deviceId(): String {
    val file = File(context.noBackupFilesDir, "folderSyncDeviceId")
    return file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
      ?: UUID.randomUUID().toString().also { file.writeText(it) }
  }

  private data class BackoffState(
    val failures: Int,
    val nextAttemptAt: Long,
  )

  private data class PendingRemote(
    val scope: SyncScope.Remote,
    val label: String,
    val placesSince: Long,
    val roots: List<Uri>,
  )

  private companion object {
    const val INITIAL_BACKOFF_MS = 30_000L
    const val MAX_BACKOFF_MS = 15 * 60_000L
    const val MAX_BACKOFF_DOUBLINGS = 10
  }
}
