package voice.core.playback.playstate

import androidx.datastore.core.DataStore
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test
import voice.core.data.BookId
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.repo.BookRepository
import voice.core.data.sleeptimer.SleepStop
import voice.core.featureflag.MemoryFeatureFlag
import voice.core.playback.history.PlaybackIntentHolder
import voice.core.playback.session.MediaId
import voice.core.playback.session.search.book
import voice.core.sleeptimer.SleepProgressGate
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

class PositionUpdaterTest {

  @Test
  fun `disabling experimental persistence restarts the save cadence immediately`() = runTest {
    val repo = mockk<BookRepository> {
      coEvery { updateProgress(any(), any(), any(), any()) } returns true
    }
    val featureFlag = MemoryFeatureFlag(true)
    val playStateManager = PlayStateManager().apply {
      playState = PlayStateManager.PlayState.Playing
    }
    val player = player(mediaItem(BookId("book"), ChapterId("chapter")), positionMs = { 1_000L })
    val updater = PositionUpdater(
      repo,
      this,
      playStateManager,
      featureFlag,
      FakeGate(),
      MemorySleepStopStore(),
      intentHolder(),
    )

    updater.attachTo(player)
    runCurrent()
    advanceTimeBy(1.minutes.inWholeMilliseconds)
    coVerify(exactly = 0) { repo.updateProgress(any(), any(), any(), any()) }

    featureFlag.value = false
    runCurrent()
    advanceTimeBy(999L)
    runCurrent()
    coVerify(exactly = 0) { repo.updateProgress(any(), any(), any(), any()) }

    advanceTimeBy(1L)
    runCurrent()
    coVerify(exactly = 1) { repo.updateProgress(any(), any(), any(), any()) }
    updater.release()
  }

  @Test
  fun `book switch saves the old and new book positions`() = runTest {
    val oldBook = testBook("old")
    val newBook = testBook("new")
    val contents = mutableMapOf(
      oldBook.id to oldBook.content,
      newBook.id to newBook.content,
    )
    val lastPlayedAt = slot<Instant>()
    val repo = mockk<BookRepository> {
      coEvery { updateProgress(any(), any(), any(), capture(lastPlayedAt)) } answers {
        val id = firstArg<BookId>()
        val chapterId = secondArg<ChapterId>()
        val content = contents.getValue(id)
        if (chapterId in content.chapters) {
          contents[id] = content.copy(
            currentChapter = chapterId,
            positionInChapter = thirdArg(),
            lastPlayedAt = lastPlayedAt.captured,
          )
          true
        } else {
          false
        }
      }
    }
    val oldItem = mediaItem(oldBook.id, oldBook.currentChapter.id)
    val newItem = mediaItem(newBook.id, newBook.currentChapter.id)
    val updater = PositionUpdater(
      repo,
      this,
      PlayStateManager(),
      MemoryFeatureFlag(false),
      FakeGate(),
      MemorySleepStopStore(),
      intentHolder(),
    )
    updater.attachTo(player(newItem, positionMs = { 1_200L }))

    updater.onPositionDiscontinuity(
      positionInfo(oldItem, 299_000L),
      positionInfo(newItem, 1_200L),
      Player.DISCONTINUITY_REASON_REMOVE,
    )
    runCurrent()

    contents.getValue(oldBook.id).positionInChapter shouldBe 299_000L
    contents.getValue(newBook.id).positionInChapter shouldBe 1_200L
    updater.release()
  }

  @Test
  fun `event flush captures the position before its coroutine runs`() = runTest {
    val book = testBook("book")
    var positionMs = 1_000L
    var saved = book.content
    val lastPlayedAt = slot<Instant>()
    val repo = mockk<BookRepository> {
      coEvery { updateProgress(book.id, any(), any(), capture(lastPlayedAt)) } answers {
        saved = saved.copy(
          currentChapter = secondArg(),
          positionInChapter = thirdArg(),
          lastPlayedAt = lastPlayedAt.captured,
        )
        true
      }
    }
    val updater = PositionUpdater(
      repo,
      this,
      PlayStateManager(),
      MemoryFeatureFlag(false),
      FakeGate(),
      MemorySleepStopStore(),
      intentHolder(),
    )
    updater.attachTo(player(mediaItem(book.id, book.currentChapter.id)) { positionMs })

    updater.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
    positionMs = 9_000L
    runCurrent()

    saved.positionInChapter shouldBe 1_000L
    updater.release()
  }

  @Test
  fun `the sleep tail records a floor instead of moving the saved position`() = runTest {
    val book = testBook("night")
    var saved = book.content
    val lastPlayedAt = slot<Instant>()
    val repo = mockk<BookRepository> {
      coEvery { updateProgress(book.id, any(), any(), capture(lastPlayedAt)) } answers {
        saved = saved.copy(
          currentChapter = secondArg(),
          positionInChapter = thirdArg(),
          lastPlayedAt = lastPlayedAt.captured,
        )
        true
      }
    }
    val gate = FakeGate()
    val stops = MemorySleepStopStore()
    val playStateManager = PlayStateManager().apply {
      playState = PlayStateManager.PlayState.Playing
    }
    val updater = PositionUpdater(
      repo,
      this,
      playStateManager,
      MemoryFeatureFlag(false),
      gate,
      stops,
      intentHolder(),
    )
    updater.attachTo(player(mediaItem(book.id, book.currentChapter.id), positionMs = { 5_000L }))
    runCurrent()
    advanceTimeBy(1_001L)
    runCurrent()
    saved.positionInChapter shouldBe 5_000L

    gate.stopCounting()
    advanceTimeBy(2_001L)
    runCurrent()

    // the book keeps the last honest position ...
    saved.positionInChapter shouldBe 5_000L
    // ... and the tail leaves its own marker for the morning question
    stops.data.value?.floorPositionMs shouldBe 5_000L
    stops.data.value?.bookId shouldBe book.id.value
    updater.release()
  }

  @Test
  fun `suppressed auto-rewind discontinuity does not overwrite the sleep stop`() = runTest {
    val book = testBook("night")
    val repo = mockk<BookRepository> {
      coEvery { updateBook(any(), any()) } just Runs
    }
    val gate = FakeGate()
    val stops = MemorySleepStopStore(
      SleepStop(
        runId = 0L,
        bookId = book.id.value,
        chapterId = book.currentChapter.id.value,
        floorPositionMs = 4_000L,
        stoppedPositionMs = 7_000L,
        stoppedChapterId = book.currentChapter.id.value,
        atEpochMillis = 1_000L,
      ),
    )
    gate.stopCounting()
    val holder = intentHolder(suppressNextSeek = true)
    val updater = PositionUpdater(repo, this, PlayStateManager(), MemoryFeatureFlag(false), gate, stops, holder)
    val item = mediaItem(book.id, book.currentChapter.id)
    updater.attachTo(player(item, positionMs = { 0L }))

    // The sleep-timer pause rewinds a moment after stopping; the discontinuity is suppressed.
    updater.onPositionDiscontinuity(
      positionInfo(item, 7_000L),
      positionInfo(item, 0L),
      Player.DISCONTINUITY_REASON_SEEK,
    )
    runCurrent()

    stops.data.value?.stoppedPositionMs shouldBe 7_000L
    updater.release()
  }
}

private class FakeGate : SleepProgressGate {
  private val _state = MutableStateFlow(SleepProgressGate.State(counting = true, runId = 0L))
  override val state: StateFlow<SleepProgressGate.State> = _state.asStateFlow()

  override fun stopCounting() {
    _state.value = SleepProgressGate.State(counting = false, runId = _state.value.runId + 1)
  }

  override fun resumeCounting() {
    _state.value = _state.value.copy(counting = true)
  }
}

private class MemorySleepStopStore(initial: SleepStop? = null) : DataStore<SleepStop?> {
  private val state = MutableStateFlow(initial)
  override val data = state.asStateFlow()

  override suspend fun updateData(transform: suspend (t: SleepStop?) -> SleepStop?): SleepStop? {
    val updated = transform(state.value)
    state.value = updated
    return updated
  }
}

private fun testBook(id: String) = book(
  id = BookId(id),
  chapters = listOf(
    Chapter(
      id = ChapterId("$id-chapter"),
      name = id,
      duration = 600_000L,
      fileLastModified = Instant.EPOCH,
      markData = emptyList(),
    ),
  ),
)

private fun mediaItem(
  bookId: BookId,
  chapterId: ChapterId,
): MediaItem = MediaItem.Builder()
  .setMediaId(Json.encodeToString(MediaId.serializer(), MediaId.Chapter(bookId, chapterId)))
  .build()

private fun player(
  mediaItem: MediaItem,
  positionMs: () -> Long,
): Player = mockk(relaxed = true) {
  every { currentMediaItem } returns mediaItem
  every { currentPosition } answers { positionMs() }
}

private fun positionInfo(
  mediaItem: MediaItem,
  positionMs: Long,
) = Player.PositionInfo(
  null,
  0,
  mediaItem,
  null,
  0,
  positionMs,
  positionMs,
  C.INDEX_UNSET,
  C.INDEX_UNSET,
)

private fun intentHolder(suppressNextSeek: Boolean = false): PlaybackIntentHolder {
  return mockk(relaxed = true) {
    every { this@mockk.suppressNextSeek } returns suppressNextSeek
  }
}
