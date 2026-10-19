package voice.core.foldersync

import android.content.Context
import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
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
import kotlinx.coroutines.sync.withLock
import voice.core.common.DispatcherProvider
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.Bookmark
import voice.core.data.ListeningEventType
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

  private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)

  // two syncs at once could both move the same book and add the jump to its history twice
  private val lock = Mutex()
  private var started = false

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
      ),
    ) { }
      .debounce(3.seconds)
      .collect { sync() }
  }

  internal suspend fun sync() {
    lock.withLock {
      val folders = audiobookFolders.all().first()
      val deviceLabel = deviceLabelStore.data.first()
      folders
        .filterKeys { it != FolderType.Downloads }
        .values
        .flatten()
        .map { it.uri }
        .filter { it.scheme != "file" }
        // SAF folders keep the exact upstream Voice format (no label), so a folder shared with Voice stays compatible
        .forEach { folder -> syncScope(SyncScope.Folder(folder), label = null) { books -> books.keyedIn(folder) } }
      val profile = profileStore.data.first()
      if (profile != null) {
        val roots = folders[FolderType.Downloads].orEmpty().map { it.uri }
        remoteSources.all().forEach { source ->
          syncScope(SyncScope.Remote(source.id, profile), "$profile · $deviceLabel") { books -> books.keyedUnder(roots) }
        }
      }
      // mid-scan, the book played last may not be in the library yet
      if (!mediaScanTrigger.scannerActive.first()) continueBookPlayedLast()
    }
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
    keyed: (List<Book>) -> List<KeyedBook>,
  ) {
    // without a file of its own, the files of the other devices would undo the renames and deletions made here
    if (!syncStore.canWrite(syncScope)) return
    val books = keyed(bookRepository.all())
    if (books.isEmpty()) return
    val bookmarks = bookmarkRepo.flow().first().groupBy { it.chapterId }
    val sessions = listeningSessionRepo.allSessions().first().groupBy { it.bookId }
    // writing without its own file would lose the times in it, so the scope waits for the next sync
    val files = inScope(syncScope) { syncStore.read(syncScope) } ?: return
    val ownFile = files[ownFileName]
    val own = ownFile?.books.orEmpty()
    val others = (files - ownFileName).values
    val now = clock.millis()
    val synced = books.groupBy(keySelector = { it.key }, valueTransform = { it.book })
      .mapValues { (key, copies) ->
        val mine = copies.toSyncedBook(bookmarks, sessions, deviceId(), own[key], ownFileExists = ownFile != null, now = now)
        val newest = others.mapNotNull { it.books[key] }.fold(mine, SyncedBook::with)
        // before writing, so if the app stops in between, the next sync sends back what it took, not what it replaced
        takeOver(copies, mine, newest)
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
  ) {
    val place = newest.place
    if (place != null && place != mine.place) {
      copies.forEach { takeOver(it.id, place) }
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
  ) {
    val book = bookRepository.get(bookId) ?: return
    val position = book.positionFrom(remote, now = clock.millis()) ?: return
    val isCurrent = currentBookStore.data.first() == bookId
    if (isCurrent && playStateManager.playState == PlayStateManager.PlayState.Playing) {
      // what plays here is newer than anything another device wrote
      return
    }
    Logger.d("Taking over a position from another device (current=$isCurrent)")
    // the player fails on a speed of 0 or less, and would again every time it loads the book
    val speed = remote.speed.takeIf { it > 0 } ?: book.content.playbackSpeed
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

  private suspend inline fun <T> inScope(
    syncScope: SyncScope,
    action: () -> T,
  ): T? = try {
    action()
  } catch (e: IOException) {
    Logger.w(e, "Could not sync $syncScope")
    mark(syncScope, e.message ?: e.javaClass.simpleName)
    null
  } catch (e: SecurityException) {
    // the listener took away the access to the folder
    Logger.w(e, "Could not sync $syncScope")
    mark(syncScope, e.message ?: e.javaClass.simpleName)
    null
  } catch (e: IllegalArgumentException) {
    // how the storage provider reports a file or storage that went away since the last query
    Logger.w(e, "Could not sync $syncScope")
    mark(syncScope, e.message ?: e.javaClass.simpleName)
    null
  }

  // not backed up, so a phone restored from a backup counts as another device
  private fun deviceId(): String {
    val file = File(context.noBackupFilesDir, "folderSyncDeviceId")
    return file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
      ?: UUID.randomUUID().toString().also { file.writeText(it) }
  }
}
