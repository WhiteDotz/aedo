package voice.core.foldersync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import voice.core.common.DispatcherProvider
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.ListeningEventType
import voice.core.data.ListeningSession
import voice.core.data.folders.AudiobookFolders
import voice.core.data.folders.DocumentFileWithUri
import voice.core.data.folders.FolderType
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.BookmarkRepo
import voice.core.data.repo.ListeningSessionRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.data.syncKey
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.scanner.MediaScanTrigger
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class FolderSyncTest {

  private val scope = TestScope()
  private val playerController = mockk<PlayerController>(relaxUnitFun = true)
  private val playStateManager = PlayStateManager()
  private val currentBookStore = MemoryDataStore<BookId?>(null)
  private val scannerActive = MutableStateFlow(false)
  private val mediaScanTrigger = mockk<MediaScanTrigger> {
    every { scannerActive } returns this@FolderSyncTest.scannerActive
  }
  private val written = mutableListOf<SyncFile>()
  private val syncStore = mockk<SyncStore> {
    coEvery { canWrite(any()) } returns true
    coEvery { read(any()) } returns emptyMap()
    coEvery { write(SyncScope.Folder(folder()), any(), capture(written)) } returns Unit
  }
  private val audiobookFolders = mockk<AudiobookFolders> {
    every { all() } returns flowOf(
      mapOf(FolderType.Root to listOf(DocumentFileWithUri(documentFile = mockk(), uri = folder()))),
    )
  }

  @Test
  fun `a newer place from another device is taken over with its speed`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000, playbackSpeed = 1.25F)
    val repo = MemoryBookRepository(book)
    otherDevice(book, SyncedBook(place = place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000)))

    folderSync(repo).sync()

    val content = repo.get(book.id)!!.content
    assertEquals(book.chapters[1].id, content.currentChapter)
    assertEquals(3000, content.positionInChapter)
    assertEquals(Instant.ofEpochMilli(2000), content.lastPlayedAt)
    assertEquals(1.5F, content.playbackSpeed)
    verify(exactly = 0) { playerController.setPosition(any(), any(), any()) }
  }

  @Test
  fun `a speed the player can't play is not taken over`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000, playbackSpeed = 1.25F)
    val repo = MemoryBookRepository(book)

    folderSync(repo).takeOver(book.id, place(file = 1, position = 3000, speed = 0F, playedAt = 2000))

    val content = repo.get(book.id)!!.content
    assertEquals(3000, content.positionInChapter)
    assertEquals(1.25F, content.playbackSpeed)
  }

  @Test
  fun `a newer place for the paused current book is parked, not applied`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }

    val folderSync = folderSync(repo)
    folderSync.takeOver(book.id, place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000), deviceLabel = "luis · Pixel")

    assertEquals(book, repo.get(book.id))
    verify(exactly = 0) { playerController.setPosition(any(), any(), any()) }
    val pending = folderSync.pending.value!!
    assertEquals(book.id, pending.bookId)
    assertEquals(3000, pending.to.positionInChapter)
    assertEquals(book.chapters[1].id, pending.to.chapterId)
    assertEquals(5000, pending.from.positionInChapter)
    assertEquals("luis · Pixel", pending.deviceLabel)
  }

  @Test
  fun `applyPending moves the loaded book to the new place and speed and clears it`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }
    coEvery { playerController.livePlaybackState(book.id) } returns mockk()
    val folderSync = folderSync(repo)
    folderSync.takeOver(book.id, place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000))

    val applied = folderSync.applyPending(book.id)

    assertEquals(3000, applied!!.to.positionInChapter)
    assertNull(folderSync.pending.value)
    val content = repo.get(book.id)!!.content
    assertEquals(book.chapters[1].id, content.currentChapter)
    assertEquals(3000, content.positionInChapter)
    assertEquals(1.5F, content.playbackSpeed)
    assertEquals(Instant.ofEpochMilli(2000), content.lastPlayedAt)
    verify {
      playerController.setPosition(
        time = 3000,
        id = book.chapters[1].id,
        tag = ListeningEventType.OtherDevice,
      )
      playerController.setSpeed(1.5F)
    }
  }

  @Test
  fun `undo restores the previous place with a fresh lastPlayedAt`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000, playbackSpeed = 1.25F)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }
    coEvery { playerController.livePlaybackState(book.id) } returns mockk()
    val folderSync = folderSync(repo)
    folderSync.takeOver(book.id, place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000))
    val applied = folderSync.applyPending(book.id)!!

    folderSync.undo(applied)

    val content = repo.get(book.id)!!.content
    assertEquals(book.chapters[0].id, content.currentChapter)
    assertEquals(5000, content.positionInChapter)
    assertEquals(1.25F, content.playbackSpeed)
    assertEquals(Instant.ofEpochMilli(NOW), content.lastPlayedAt)
    verify { playerController.setPosition(time = 5000, id = book.chapters[0].id, tag = ListeningEventType.OtherDevice) }
  }

  @Test
  fun `applyPending for another book returns null and keeps the pending one`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val folderSync = folderSync(MemoryBookRepository(book))
    currentBookStore.updateData { book.id }
    folderSync.takeOver(book.id, place(file = 1, position = 3000, playedAt = 2000))

    assertNull(folderSync.applyPending(BookId("other")))
    assertEquals(book.id, folderSync.pending.value?.bookId)
  }

  @Test
  fun `the book playing here stays where it is`() = scope.runTest {
    val book = book(lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }
    playStateManager.playState = PlayStateManager.PlayState.Playing

    folderSync(repo).takeOver(book.id, place(playedAt = 2000))

    assertEquals(book, repo.get(book.id))
    verify(exactly = 0) { playerController.setPosition(any(), any(), any()) }
  }

  @Test
  fun `the place played here is written into the folder`() = scope.runTest {
    val book = book(currentFile = 1, position = 3000, lastPlayedAt = 2000)

    folderSync(MemoryBookRepository(book)).start()
    testScheduler.advanceTimeBy(4.seconds)

    assertEquals(
      expected = listOf(SyncFile(mapOf(book.key() to SyncedBook(place = place(file = 1, position = 3000, playedAt = 2000))))),
      actual = written,
    )
  }

  @Test
  fun `a sync request takes over a newer place`() = scope.runTest {
    val book = book(lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    otherDevice(book, SyncedBook(place = place(position = 3000, playedAt = 2000)))

    folderSync(repo).requestSync()
    testScheduler.runCurrent()

    assertEquals(3000, repo.get(book.id)!!.content.positionInChapter)
  }

  @Test
  fun `without a current book, the book played last on another device becomes the current one`() = scope.runTest {
    val older = book(path = "Older", fileSizes = listOf(10, 20))
    val newer = book(path = "Newer", fileSizes = listOf(30, 40))
    coEvery { syncStore.read(SyncScope.Folder(folder())) } returns mapOf(
      "sync-other.json" to SyncFile(
        mapOf(
          older.key() to SyncedBook(place = place(playedAt = 1000)),
          newer.key() to SyncedBook(place = place(playedAt = 2000)),
        ),
      ),
    )

    folderSync(MemoryBookRepository(older, newer)).sync()

    assertEquals(newer.id, currentBookStore.data.first())
  }

  @Test
  fun `the current book stays when another book was played on another device`() = scope.runTest {
    val current = book(path = "Current", fileSizes = listOf(10, 20), lastPlayedAt = 1000)
    val other = book(path = "Other", fileSizes = listOf(30, 40))
    currentBookStore.updateData { current.id }
    otherDevice(other, SyncedBook(place = place(playedAt = 2000)))

    folderSync(MemoryBookRepository(current, other)).sync()

    assertEquals(current.id, currentBookStore.data.first())
  }

  @Test
  fun `no book becomes the current one while the library is scanned`() = scope.runTest {
    val book = book()
    otherDevice(book, SyncedBook(place = place(playedAt = 2000)))
    scannerActive.value = true

    folderSync(MemoryBookRepository(book)).sync()

    assertNull(currentBookStore.data.first())
  }

  @Test
  fun `no book becomes the current one when none was played`() = scope.runTest {
    folderSync(MemoryBookRepository(book())).sync()

    assertNull(currentBookStore.data.first())
  }

  @Test
  fun `a name from another device is taken, and not sent back`() = scope.runTest {
    val book = book()
    val repo = MemoryBookRepository(book)
    val name = SyncedText("Other", changedAt = 1000)
    otherDevice(book, SyncedBook(name = name))
    val folderSync = folderSync(repo)

    folderSync.sync()
    ownFile(folderSync, written.single())
    folderSync.sync()

    assertEquals("Other", repo.get(book.id)!!.content.customName)
    assertEquals(listOf(SyncFile(mapOf(book.key() to SyncedBook(name = name)))), written)
  }

  @Test
  fun `a name from another device that is the files' name here is not written`() = scope.runTest {
    val book = book(path = "Book")
    val repo = MemoryBookRepository(book)
    otherDevice(book, SyncedBook(name = SyncedText("Book", changedAt = 1000)))

    folderSync(repo).sync()

    assertNull(repo.get(book.id)!!.content.customName)
    assertEquals(emptyList(), written)
  }

  @Test
  fun `a custom name equal to the files' name is written anyway`() = scope.runTest {
    // VoicePlus keeps no separate files' name once a title is overridden, so this device can't tell the two
    // apart; the other devices can (withSyncedName) and treat it as no rename.
    val book = book(path = "Book", customName = "Book", currentFile = 1, position = 3000, lastPlayedAt = 2000)

    folderSync(MemoryBookRepository(book)).sync()

    assertEquals(
      listOf(SyncFile(mapOf(book.key() to SyncedBook(place = place(), name = SyncedText("Book", changedAt = 0))))),
      written,
    )
  }

  @Test
  fun `a name written before that is the files' name goes away`() = scope.runTest {
    val book = book(path = "Book")
    val folderSync = folderSync(MemoryBookRepository(book))
    ownFile(folderSync, SyncFile(mapOf(book.key() to SyncedBook(name = SyncedText("Book", changedAt = 0)))))

    folderSync.sync()

    assertEquals(listOf(SyncFile(emptyMap())), written)
  }

  @Test
  fun `a name given here wins over an older one from another device`() = scope.runTest {
    val book = book(customName = "Mine")
    val repo = MemoryBookRepository(book)
    val folderSync = folderSync(repo)
    coEvery { syncStore.read(SyncScope.Folder(folder())) } returns mapOf(
      folderSync.ownFileName to SyncFile(mapOf(book.key() to SyncedBook(name = SyncedText("Earlier", changedAt = 1000)))),
      "sync-other.json" to SyncFile(mapOf(book.key() to SyncedBook(name = SyncedText("Other", changedAt = 2000)))),
    )

    folderSync.sync()

    assertEquals("Mine", repo.get(book.id)!!.content.customName)
    assertEquals(SyncedText("Mine", changedAt = NOW), written.single().books[book.key()]!!.name)
  }

  @Test
  fun `a listening session that ends after the position was synced triggers another sync`() = scope.runTest {
    val book = book(currentFile = 1, position = 3000, lastPlayedAt = 2000)
    val sessions = MutableStateFlow<List<ListeningSession>>(emptyList())
    val folderSync = folderSync(MemoryBookRepository(book), sessions = sessions)
    folderSync.start()
    advanceTimeBy(4.seconds)
    val writtenBefore = written.size

    sessions.value = listOf(
      ListeningSession(
        id = 7,
        bookId = book.id,
        chapterId = book.chapters[1].id,
        startedAt = Instant.ofEpochMilli(1000),
        endedAt = Instant.ofEpochMilli(2000),
        durationMs = 1000,
        startPositionMs = 2000,
        endPositionMs = 3000,
      ),
    )
    advanceTimeBy(4.seconds)

    assertEquals(writtenBefore + 1, written.size)
    assertEquals(1, written.last().books.getValue(book.key()).sessions.size)
  }

  @Test
  fun `nothing is written when nothing changed`() = scope.runTest {
    val book = book(lastPlayedAt = 2000)
    val folderSync = folderSync(MemoryBookRepository(book))
    ownFile(folderSync, SyncFile(mapOf(book.key() to SyncedBook(place = place(file = 0, position = 0, playedAt = 2000)))))

    folderSync.sync()

    assertEquals(emptyList(), written)
  }

  @Test
  fun `a folder that can't be read is left alone`() = scope.runTest {
    val book = book(lastPlayedAt = 2000)
    coEvery { syncStore.read(SyncScope.Folder(folder())) } throws IOException()

    folderSync(MemoryBookRepository(book)).sync()

    assertEquals(emptyList(), written)
  }

  @Test
  fun `a folder Voice can only read is left alone`() = scope.runTest {
    val book = book(lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    otherDevice(book, SyncedBook(place = place(position = 3000, playedAt = 2000)))
    coEvery { syncStore.canWrite(SyncScope.Folder(folder())) } returns false

    folderSync(repo).sync()

    assertEquals(book, repo.get(book.id))
    assertEquals(emptyList(), written)
  }

  @Test
  fun `a book that is missing keeps its entry`() = scope.runTest {
    val book = book(lastPlayedAt = 2000)
    val folderSync = folderSync(MemoryBookRepository(book))
    val missing = SyncedBook(name = SyncedText("Missing", changedAt = 1000))
    ownFile(folderSync, SyncFile(mapOf("missing" to missing)))

    folderSync.sync()

    assertEquals(missing, written.single().books["missing"])
  }

  @Test
  fun `a bookmark from another device goes into the copy played last, and is not sent back`() = scope.runTest {
    val older = book(path = "Book", lastPlayedAt = 1000)
    val newer = book(path = "Copy of Book", lastPlayedAt = 2000)
    val bookmark = newer.bookmark(file = 1, time = 1000, addedAt = 100)
    val bookmarkRepo = spyk(MemoryBookmarkRepo())
    otherDevice(newer, SyncedBook(bookmarks = mapOf(bookmark.id.value to bookmark.synced(changedAt = 1500))))
    val folderSync = folderSync(MemoryBookRepository(older, newer), bookmarkRepo)

    folderSync.sync()
    ownFile(folderSync, written.single())
    folderSync.sync()

    assertEquals(listOf(bookmark), bookmarkRepo.bookmarks.value)
    coVerify(exactly = 1) { bookmarkRepo.addBookmark(any()) }
    assertEquals(bookmark.synced(changedAt = 1500), written.single().books[newer.key()]!!.bookmarks[bookmark.id.value])
  }

  @Test
  fun `a bookmark deleted on another device is deleted here`() = scope.runTest {
    val book = book()
    val bookmark = book.bookmark(addedAt = 100)
    val bookmarkRepo = MemoryBookmarkRepo(bookmark)
    otherDevice(book, SyncedBook(deletedBookmarks = mapOf(bookmark.id.value to 2000)))

    folderSync(MemoryBookRepository(book), bookmarkRepo).sync()

    assertEquals(emptyList(), bookmarkRepo.bookmarks.value)
    assertEquals(
      expected = SyncFile(mapOf(book.key() to SyncedBook(deletedBookmarks = mapOf(bookmark.id.value to 2000)))),
      actual = written.single(),
    )
  }

  @Test
  fun `a parked place is dropped when the book was played here since`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }
    val folderSync = folderSync(repo)
    folderSync.takeOver(book.id, place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000))
    repo.updateBook(book.id) { it.copy(positionInChapter = 7000, lastPlayedAt = Instant.ofEpochMilli(3000)) }

    assertNull(folderSync.applyPending(book.id))

    assertNull(folderSync.pending.value)
    assertEquals(7000, repo.get(book.id)!!.content.positionInChapter)
  }

  @Test
  fun `a parked place is not applied while the book is playing`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    currentBookStore.updateData { book.id }
    val folderSync = folderSync(repo)
    folderSync.takeOver(book.id, place(file = 1, position = 3000, speed = 1.5F, playedAt = 2000))
    playStateManager.playState = PlayStateManager.PlayState.Playing

    assertNull(folderSync.applyPending(book.id))

    assertNull(folderSync.pending.value)
    assertEquals(5000, repo.get(book.id)!!.content.positionInChapter)
  }

  @Test
  fun `an unexpected error while syncing a scope is recorded, not thrown`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    coEvery { syncStore.read(SyncScope.Folder(folder())) } throws IllegalStateException("boom")
    val folderSync = folderSync(MemoryBookRepository(book))

    folderSync.sync()

    assertEquals("boom", folderSync.status.value[SyncScope.Folder(folder())]?.lastError)
  }

  @Test
  fun `a place from a clock far in the future is neither taken nor written back`() = scope.runTest {
    val book = book(currentFile = 0, position = 5000, lastPlayedAt = 1000)
    val repo = MemoryBookRepository(book)
    otherDevice(book, SyncedBook(place = place(file = 1, position = 3000, speed = 1F, playedAt = NOW + 2 * 24 * 60 * 60 * 1000L)))

    folderSync(repo).sync()

    assertEquals(5000, repo.get(book.id)!!.content.positionInChapter)
    assertEquals(place(file = 0, position = 5000, speed = 1F, playedAt = 1000), written.last().books[book.key()]?.place)
  }

  @Test
  fun `after switching profile, progress from before the switch is not exported to the new profile`() = scope.runTest {
    downloadsOnly()
    val before = downloadedBook(path = "src1/Before", currentFile = 1, position = 3000, lastPlayedAt = 2000)
    val after = downloadedBook(path = "src1/After", fileSizes = listOf(30, 40), currentFile = 1, position = 4000, lastPlayedAt = 6000)
    val repo = MemoryBookRepository(before, after)
    val ana = SyncScope.Remote("src1", "ana")
    val luis = SyncScope.Remote("src1", "luis")
    val anaFiles = mutableListOf<SyncFile>()
    val luisFiles = mutableListOf<SyncFile>()
    coEvery { syncStore.write(ana, any(), capture(anaFiles)) } returns Unit
    coEvery { syncStore.write(luis, any(), capture(luisFiles)) } returns Unit

    folderSync(repo, profile = "ana", sources = listOf(source("src1"))).sync()
    assertNotNull(anaFiles.single().books[before.key()]?.place)

    folderSync(repo, profile = "luis", sources = listOf(source("src1"))).sync()
    val exported = luisFiles.single().books
    assertNull(exported[before.key()]?.place)
    assertEquals(4000, exported[after.key()]?.place?.position)
  }

  private fun downloadsOnly() {
    every { audiobookFolders.all() } returns flowOf(
      mapOf(FolderType.Downloads to listOf(DocumentFileWithUri(documentFile = mockk(), uri = downloadsRoot()))),
    )
  }

  @Test
  fun `downloaded books are written to the remote scope of the chosen profile`() = scope.runTest {
    downloadsOnly()
    val book = downloadedBook(currentFile = 1, position = 3000, lastPlayedAt = 2000)
    val remoteWritten = mutableListOf<SyncFile>()
    coEvery { syncStore.write(SyncScope.Remote("src1", "ana"), any(), capture(remoteWritten)) } returns Unit

    folderSync(MemoryBookRepository(book), profile = "ana", sources = listOf(source("src1"))).sync()

    assertEquals(
      listOf(SyncFile(books = mapOf(book.key() to SyncedBook(place = place())), label = "ana · Pixel")),
      remoteWritten,
    )
    assertEquals(emptyList(), written)
  }

  @Test
  fun `without a profile no remote scope is synced`() = scope.runTest {
    downloadsOnly()
    val book = downloadedBook(currentFile = 1, position = 3000, lastPlayedAt = 2000)

    folderSync(MemoryBookRepository(book), profile = null, sources = listOf(source("src1"))).sync()

    coVerify(exactly = 0) { syncStore.write(ofType<SyncScope.Remote>(), any(), any()) }
  }

  @Test
  fun `a failed remote write marks the scope pending and retries after its backoff`() = scope.runTest {
    downloadsOnly()
    val book = downloadedBook(currentFile = 1, position = 3000, lastPlayedAt = 2000)
    val remote = SyncScope.Remote("src1", "ana")
    coEvery { syncStore.write(remote, any(), any()) } throws IOException("down") andThen Unit
    val clock = MutableClock(NOW)
    val folderSync = folderSync(
      repo = MemoryBookRepository(book),
      profile = "ana",
      sources = listOf(source("src1")),
      clock = clock,
    )

    folderSync.sync()
    assertEquals(true, folderSync.status.value[remote]?.pending)
    assertEquals("down", folderSync.status.value[remote]?.lastError)

    // an emission right away must not hammer a server that just failed
    folderSync.sync()
    coVerify(exactly = 1) { syncStore.write(remote, any(), any()) }

    clock.now += 31_000
    folderSync.sync()
    assertEquals(false, folderSync.status.value[remote]?.pending)
    assertEquals(Instant.ofEpochMilli(NOW + 31_000), folderSync.status.value[remote]?.lastSuccessAt)
    coVerify(exactly = 2) { syncStore.write(remote, any(), any()) }
  }

  @Test
  fun `remote scopes are skipped without a validated network`() = scope.runTest {
    downloadsOnly()
    val book = downloadedBook(currentFile = 1, position = 3000, lastPlayedAt = 2000)
    val remote = SyncScope.Remote("src1", "ana")
    coEvery { syncStore.write(remote, any(), any()) } returns Unit
    val folderSync = folderSync(
      repo = MemoryBookRepository(book),
      profile = "ana",
      sources = listOf(source("src1")),
      networkGate = SyncNetworkGate { false },
    )

    folderSync.sync()

    coVerify(exactly = 0) { syncStore.read(remote) }
    coVerify(exactly = 0) { syncStore.write(remote, any(), any()) }
  }

  @Test
  fun `a sync already in flight absorbs another request`() = scope.runTest {
    val book = book(lastPlayedAt = 2000)
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    coEvery { syncStore.read(SyncScope.Folder(folder())) } coAnswers {
      entered.complete(Unit)
      release.await()
      emptyMap()
    }
    val folderSync = folderSync(MemoryBookRepository(book))

    val first = launch { folderSync.sync() }
    runCurrent()
    entered.await()
    folderSync.requestSync()
    runCurrent()
    release.complete(Unit)
    first.join()

    coVerify(exactly = 1) { syncStore.read(SyncScope.Folder(folder())) }
  }

  @Test
  fun `a failed scope waits for its backoff before retrying`() = scope.runTest {
    val book = book(lastPlayedAt = 2000)
    coEvery { syncStore.read(SyncScope.Folder(folder())) } throws IOException("down")
    val clock = MutableClock(NOW)
    val folderSync = folderSync(MemoryBookRepository(book), clock = clock)

    folderSync.sync()
    folderSync.sync()
    coVerify(exactly = 1) { syncStore.read(SyncScope.Folder(folder())) }

    clock.now += 31_000
    folderSync.sync()
    coVerify(exactly = 2) { syncStore.read(SyncScope.Folder(folder())) }
  }

  @Test
  fun `bookmarks and sessions are loaded once for every scope in a sync`() = scope.runTest {
    val firstBook = book(tree = "primary:Audiobooks", path = "One", lastPlayedAt = 2000)
    val secondBook = book(tree = "primary:Other", path = "Two", lastPlayedAt = 2000)
    every { audiobookFolders.all() } returns flowOf(
      mapOf(
        FolderType.Root to listOf(
          DocumentFileWithUri(documentFile = mockk(), uri = folder("primary:Audiobooks")),
          DocumentFileWithUri(documentFile = mockk(), uri = folder("primary:Other")),
        ),
      ),
    )
    val bookmarkRepo = spyk(MemoryBookmarkRepo())
    val listeningSessionRepo = mockk<ListeningSessionRepo> {
      every { allSessions() } returns MutableStateFlow<List<ListeningSession>>(emptyList())
    }
    coEvery { syncStore.write(any(), any(), any()) } returns Unit
    val folderSync = folderSync(
      repo = MemoryBookRepository(firstBook, secondBook),
      bookmarkRepo = bookmarkRepo,
      listeningSessionRepo = listeningSessionRepo,
    )

    folderSync.sync()

    verify(exactly = 1) { bookmarkRepo.flow() }
    verify(exactly = 1) { listeningSessionRepo.allSessions() }
  }

  private fun otherDevice(
    book: Book,
    synced: SyncedBook,
  ) {
    coEvery { syncStore.read(SyncScope.Folder(folder())) } returns mapOf("sync-other.json" to SyncFile(mapOf(book.key() to synced)))
  }

  private suspend fun ownFile(
    folderSync: FolderSync,
    file: SyncFile,
  ) {
    val files = syncStore.read(SyncScope.Folder(folder()))!!
    coEvery { syncStore.read(SyncScope.Folder(folder())) } returns files + (folderSync.ownFileName to file)
  }

  private fun Book.key(): String = chapters.syncKey()!!

  private fun TestScope.folderSync(
    repo: MemoryBookRepository,
    bookmarkRepo: BookmarkRepo = MemoryBookmarkRepo(),
    profile: String? = null,
    sources: List<RemoteSource> = emptyList(),
    sessions: MutableStateFlow<List<ListeningSession>> = MutableStateFlow(emptyList()),
    listeningSessionRepo: ListeningSessionRepo = mockk { every { allSessions() } returns sessions },
    networkGate: SyncNetworkGate = SyncNetworkGate { true },
    clock: Clock = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC),
  ): FolderSync {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val remoteSources = mockk<RemoteSourceRepo> {
      coEvery { all() } returns sources
      every { flow() } returns flowOf(sources)
    }
    return FolderSync(
      context = ApplicationProvider.getApplicationContext(),
      syncStore = syncStore,
      audiobookFolders = audiobookFolders,
      bookRepository = repo,
      bookmarkRepo = bookmarkRepo,
      playerController = playerController,
      playStateManager = playStateManager,
      mediaScanTrigger = mediaScanTrigger,
      remoteSources = remoteSources,
      listeningSessionRepo = listeningSessionRepo,
      currentBookStore = currentBookStore,
      profileStore = MemoryDataStore(profile),
      deviceLabelStore = MemoryDataStore("Pixel"),
      clock = clock,
      dispatcherProvider = DispatcherProvider(main = dispatcher, io = dispatcher, mainImmediate = dispatcher),
    ).also { it.networkGate = networkGate }
  }
}

private const val NOW = 5000L

private class MutableClock(var now: Long) : Clock() {
  override fun getZone(): ZoneId = ZoneOffset.UTC

  override fun withZone(zone: ZoneId): Clock = this

  override fun instant(): Instant = Instant.ofEpochMilli(now)

  override fun millis(): Long = now
}
