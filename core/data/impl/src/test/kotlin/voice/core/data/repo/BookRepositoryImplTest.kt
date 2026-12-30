package voice.core.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.repo.internals.AppDb
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class BookRepositoryImplTest {

  private lateinit var db: AppDb

  @Before
  fun setup() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, AppDb::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun teardown() = db.close()

  @Test
  fun `progress update keeps unchanged books and rebuilds only the changed one`() = runTest {
    val chapter = Chapter(ChapterId("c1"), "Chapter", 1_000L, Instant.EPOCH, emptyList())
    db.chapterDao().insert(chapter)
    val first = testContent("a", chapter.id)
    val second = testContent("b", chapter.id)
    db.bookContentDao().insert(first)
    db.bookContentDao().insert(second)
    val contentRepo = BookContentRepoImpl(db.bookContentDao())
    val repo = BookRepositoryImpl(ChapterRepoImpl(db.chapterDao()), contentRepo)

    val before = repo.flow().first()
    contentRepo.updateProgress(first.id, chapter.id, 500L, Instant.ofEpochMilli(10)) shouldBe true
    val after = repo.flow().first()

    after.single { it.id == first.id }.content.positionInChapter shouldBe 500L
    (after.single { it.id == first.id } !== before.single { it.id == first.id }) shouldBe true
    (after.single { it.id == second.id } === before.single { it.id == second.id }) shouldBe true
  }
}

private fun testContent(
  id: String,
  chapterId: ChapterId,
) = BookContent(
  id = BookId(id),
  playbackSpeed = 1f,
  skipSilence = false,
  isActive = true,
  lastPlayedAt = Instant.EPOCH,
  author = "Author",
  name = "Book $id",
  addedAt = Instant.EPOCH,
  chapters = listOf(chapterId),
  currentChapter = chapterId,
  positionInChapter = 0L,
  cover = null,
  gain = 0f,
  genre = null,
  narrator = null,
  series = null,
  part = null,
)
