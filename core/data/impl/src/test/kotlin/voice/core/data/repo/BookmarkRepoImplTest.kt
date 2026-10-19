package voice.core.data.repo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.Bookmark
import voice.core.data.ChapterId
import voice.core.data.repo.internals.AppDb
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class BookmarkRepoImplTest {

  private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDb::class.java)
    .allowMainThreadQueries()
    .build()
  private val repo = BookmarkRepoImpl(db.bookmarkDao(), db)

  private val bookId = BookId("file:///library/src1/El%20t%C3%BAnel")
  private val chapterA = ChapterId("file:///library/src1/El%20t%C3%BAnel/01.m4b")
  private val chapterOther = ChapterId("file:///library/src1/Otro/01.m4b")
  private val now = Instant.parse("2026-10-18T22:00:00Z")

  @After
  fun tearDown() = db.close()

  @Test
  fun `flow emits a clip with its range and note`() = runTest {
    repo.addBookmark(clip(chapterA, endTime = 120_000, note = "la frase del túnel"))

    val bookmark = repo.flow().first().single()

    bookmark.kind shouldBe Bookmark.Kind.Clip
    bookmark.endTime shouldBe 120_000
    bookmark.note shouldBe "la frase del túnel"
  }

  @Test
  fun `bookmarksFlow emits only the bookmarks of the book's chapters`() = runTest {
    val mine = clip(chapterA, endTime = null, note = null)
    repo.addBookmark(mine)
    repo.addBookmark(clip(chapterOther, endTime = null, note = null))

    repo.bookmarksFlow(content(chapters = listOf(chapterA))).first() shouldContainExactly listOf(mine)
  }

  private fun clip(
    chapterId: ChapterId,
    endTime: Long?,
    note: String?,
  ) = Bookmark(
    bookId = bookId,
    chapterId = chapterId,
    title = null,
    time = 90_000,
    addedAt = now,
    setBySleepTimer = false,
    id = Bookmark.Id.random(),
    kind = Bookmark.Kind.Clip,
    endTime = endTime,
    note = note,
  )

  private fun content(chapters: List<ChapterId>) = BookContent(
    id = bookId,
    playbackSpeed = 1f,
    skipSilence = false,
    isActive = true,
    lastPlayedAt = Instant.EPOCH,
    author = null,
    name = "El túnel",
    addedAt = now,
    chapters = chapters,
    currentChapter = chapters.first(),
    positionInChapter = 0,
    cover = null,
    gain = 0f,
    genre = null,
    narrator = null,
    series = null,
    part = null,
  )
}
