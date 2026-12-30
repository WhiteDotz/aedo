package voice.core.data.repo

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.repo.internals.dao.BookContentDao
import java.time.Instant

class BookContentRepoImplTest {

  @Test
  fun `progress update uses the targeted DAO path and emits the updated content`() = runTest {
    val first = book("a")
    val second = book("b")
    val dao = FakeBookContentDao(listOf(first, second))
    val repo = BookContentRepoImpl(dao)
    repo.all()

    val playedAt = Instant.ofEpochMilli(42)
    repo.updateProgress(
      id = first.id,
      currentChapter = ChapterId("a-2"),
      positionInChapter = 12_345L,
      lastPlayedAt = playedAt,
    ) shouldBe true

    dao.updateProgressCalls shouldBe 1
    dao.insertCalls shouldBe 0
    dao.allCalls shouldBe 1
    val cached = repo.get(first.id)!!
    cached.currentChapter shouldBe ChapterId("a-2")
    cached.positionInChapter shouldBe 12_345L
    cached.lastPlayedAt shouldBe playedAt
    cached.name shouldBe first.name
    repo.get(second.id) shouldBeSameInstanceAs second

    val emitted = repo.flow().first()
    emitted.single { it.id == first.id }.positionInChapter shouldBe 12_345L
    emitted.single { it.id == second.id } shouldBeSameInstanceAs second
    repo.flow(first.id).first()?.positionInChapter shouldBe 12_345L
  }

  @Test
  fun `progress update rejects a chapter that is not part of the book`() = runTest {
    val existing = book("a")
    val dao = FakeBookContentDao(listOf(existing))
    val repo = BookContentRepoImpl(dao)
    repo.all()

    repo.updateProgress(
      id = existing.id,
      currentChapter = ChapterId("not-in-book"),
      positionInChapter = 5_000L,
      lastPlayedAt = Instant.ofEpochMilli(42),
    ) shouldBe false

    dao.updateProgressCalls shouldBe 0
    dao.insertCalls shouldBe 0
    repo.get(existing.id) shouldBe existing
  }

  @Test
  fun `progress update rejects a missing book`() = runTest {
    val dao = FakeBookContentDao(emptyList())
    val repo = BookContentRepoImpl(dao)
    repo.all()

    repo.updateProgress(
      id = BookId("missing"),
      currentChapter = ChapterId("chapter"),
      positionInChapter = 5_000L,
      lastPlayedAt = Instant.ofEpochMilli(42),
    ) shouldBe false

    dao.updateProgressCalls shouldBe 0
    dao.insertCalls shouldBe 0
  }

  @Test
  fun `progress update with unchanged values does not write or emit`() = runTest {
    val existing = book("a")
    val dao = FakeBookContentDao(listOf(existing))
    val repo = BookContentRepoImpl(dao)
    repo.all()

    repo.updateProgress(
      id = existing.id,
      currentChapter = existing.currentChapter,
      positionInChapter = existing.positionInChapter,
      lastPlayedAt = existing.lastPlayedAt,
    ) shouldBe true

    dao.updateProgressCalls shouldBe 0
    dao.insertCalls shouldBe 0
  }
}

private fun book(id: String) = BookContent(
  id = BookId(id),
  playbackSpeed = 1f,
  skipSilence = false,
  isActive = true,
  lastPlayedAt = Instant.EPOCH,
  author = "Author",
  name = "Book $id",
  addedAt = Instant.EPOCH,
  chapters = listOf(ChapterId("$id-1"), ChapterId("$id-2")),
  currentChapter = ChapterId("$id-1"),
  positionInChapter = 0L,
  cover = null,
  gain = 0f,
  genre = null,
  narrator = null,
  series = null,
  part = null,
)

private class FakeBookContentDao(initial: List<BookContent>) : BookContentDao {
  private val stored = LinkedHashMap<BookId, BookContent>().apply {
    initial.forEach { put(it.id, it) }
  }
  var allCalls = 0
    private set
  var insertCalls = 0
    private set
  var updateProgressCalls = 0
    private set

  override suspend fun insertContent(content: BookContent) {
    insertCalls++
    stored[content.id] = content
  }

  override suspend fun ensureOtherShelf() = Unit

  override suspend fun ensurePlacement(bookId: String) = Unit

  override suspend fun hasPlacement(bookId: String): Boolean = true

  override suspend fun all(): List<BookContent> {
    allCalls++
    return stored.values.toList()
  }

  override suspend fun hasAny(): Boolean = stored.isNotEmpty()

  override suspend fun updateProgress(
    bookId: BookId,
    currentChapter: ChapterId,
    positionInChapter: Long,
    lastPlayedAt: Instant,
  ): Int {
    updateProgressCalls++
    val current = stored[bookId] ?: return 0
    stored[bookId] = current.copy(
      currentChapter = currentChapter,
      positionInChapter = positionInChapter,
      lastPlayedAt = lastPlayedAt,
    )
    return 1
  }

  override suspend fun search(query: String): List<BookId> {
    return stored.values.filter { it.name.contains(query, ignoreCase = true) }.map { it.id }
  }
}
