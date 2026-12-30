package voice.core.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.repo.internals.AppDb
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class BookContentRepoImplRoomTest {

  private lateinit var db: AppDb
  private lateinit var repo: BookContentRepoImpl

  @Before
  fun setup() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, AppDb::class.java)
      .allowMainThreadQueries()
      .build()
    repo = BookContentRepoImpl(db.bookContentDao())
  }

  @After
  fun teardown() = db.close()

  @Test
  fun `progress update persists only progress columns and keeps search working`() = runTest {
    val content = book()
    db.bookContentDao().insert(content)
    repo.all()

    val playedAt = Instant.ofEpochMilli(987_654)
    repo.updateProgress(
      id = content.id,
      currentChapter = ChapterId("a-2"),
      positionInChapter = 42_000L,
      lastPlayedAt = playedAt,
    ) shouldBe true

    val row = db.bookContentDao().all().single()
    row.currentChapter shouldBe ChapterId("a-2")
    row.positionInChapter shouldBe 42_000L
    row.lastPlayedAt shouldBe playedAt
    row.name shouldBe "Dune"
    row.author shouldBe "Author"
    row.isActive shouldBe true
    row.chapters shouldBe content.chapters
    db.bookContentDao().search("Dune") shouldBe listOf(content.id)
    repo.get(content.id)!!.positionInChapter shouldBe 42_000L
  }

  @Test
  fun `progress update with an unknown chapter leaves the row untouched`() = runTest {
    val content = book()
    db.bookContentDao().insert(content)
    repo.all()

    repo.updateProgress(
      id = content.id,
      currentChapter = ChapterId("not-in-book"),
      positionInChapter = 42_000L,
      lastPlayedAt = Instant.ofEpochMilli(987_654),
    ) shouldBe false

    db.bookContentDao().all().single() shouldBe content
  }
}

private fun book() = BookContent(
  id = BookId("a"),
  playbackSpeed = 1f,
  skipSilence = false,
  isActive = true,
  lastPlayedAt = Instant.EPOCH,
  author = "Author",
  name = "Dune",
  addedAt = Instant.EPOCH,
  chapters = listOf(ChapterId("a-1"), ChapterId("a-2")),
  currentChapter = ChapterId("a-1"),
  positionInChapter = 0L,
  cover = null,
  gain = 0f,
  genre = "Sci-fi",
  narrator = null,
  series = null,
  part = null,
)
