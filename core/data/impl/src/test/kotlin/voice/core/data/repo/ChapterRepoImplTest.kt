package voice.core.data.repo

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.repo.internals.dao.ChapterDao
import java.time.Instant

class ChapterRepoImplTest {

  @Test
  fun `repeated reads of the same chapter query the database once`() = runTest {
    val dao = CountingChapterDao().apply { seed(0) }
    val repo = ChapterRepoImpl(dao)

    val first = repo.get(ChapterId("c0"))
    val second = repo.get(ChapterId("c0"))

    first shouldBe chapter(0)
    second shouldBe chapter(0)
    dao.singleQueries shouldBe 1
  }

  @Test
  fun `missing chapters are not cached permanently`() = runTest {
    val dao = CountingChapterDao()
    val repo = ChapterRepoImpl(dao)

    repo.get(ChapterId("missing")) shouldBe null
    repo.get(ChapterId("missing")) shouldBe null
    dao.singleQueries shouldBe 2

    val inserted = chapter(0).copy(id = ChapterId("missing"))
    repo.put(inserted)
    repo.get(ChapterId("missing")) shouldBe inserted
  }

  @Test
  fun `put updates the cached chapter before the next read`() = runTest {
    val dao = CountingChapterDao().apply { seed(0) }
    val repo = ChapterRepoImpl(dao)
    repo.get(ChapterId("c0")) shouldBe chapter(0)

    val renamed = chapter(0).copy(name = "Renamed")
    repo.put(renamed)

    repo.get(ChapterId("c0")) shouldBe renamed
    dao.singleQueries shouldBe 1
    dao.inserts shouldBe 1
  }

  @Test
  fun `warmup loads only the chapters missing from the cache`() = runTest {
    val dao = CountingChapterDao().apply {
      seed(0)
      seed(1)
      seed(2)
    }
    val repo = ChapterRepoImpl(dao)
    repo.get(ChapterId("c0")) shouldBe chapter(0)

    repo.warmup(listOf(ChapterId("c0"), ChapterId("c1"), ChapterId("c2"), ChapterId("c2")))

    dao.batchRequests shouldBe listOf(listOf(ChapterId("c1"), ChapterId("c2")))
    dao.singleQueries shouldBe 1
    repo.get(ChapterId("c1")) shouldBe chapter(1)
    repo.get(ChapterId("c2")) shouldBe chapter(2)
    dao.singleQueries shouldBe 1
  }

  @Test
  fun `cache evicts only the least recently used chapter instead of clearing everything`() = runTest {
    val dao = CountingChapterDao()
    repeat(1001) { dao.seed(it) }
    val repo = ChapterRepoImpl(dao)

    repeat(1000) { repo.get(ChapterId("c$it")) }
    dao.singleQueries shouldBe 1000

    // Touch c0 so c1 becomes the least recently used entry.
    repo.get(ChapterId("c0")) shouldBe chapter(0)
    dao.singleQueries shouldBe 1000

    // This insert exceeds the bound and must evict only c1.
    repo.get(ChapterId("c1000")) shouldBe chapter(1000)
    dao.singleQueries shouldBe 1001

    // Entries that were not evicted are still cached: the cache was not wiped.
    repo.get(ChapterId("c0")) shouldBe chapter(0)
    repo.get(ChapterId("c2")) shouldBe chapter(2)
    dao.singleQueries shouldBe 1001

    // Only the single LRU entry has to be fetched again.
    repo.get(ChapterId("c1")) shouldBe chapter(1)
    dao.singleQueries shouldBe 1002
  }
}

private fun chapter(index: Int) = Chapter(
  id = ChapterId("c$index"),
  name = "Chapter $index",
  duration = 1_000L,
  fileLastModified = Instant.EPOCH,
  markData = emptyList(),
)

private class CountingChapterDao : ChapterDao {
  private val stored = mutableMapOf<ChapterId, Chapter>()
  var singleQueries = 0
    private set
  var inserts = 0
    private set
  val batchRequests = mutableListOf<List<ChapterId>>()

  fun seed(index: Int) {
    val seeded = chapter(index)
    stored[seeded.id] = seeded
  }

  override suspend fun chapter(id: ChapterId): Chapter? {
    singleQueries++
    return stored[id]
  }

  override suspend fun chapters(ids: List<ChapterId>): List<Chapter> {
    batchRequests += ids
    return ids.mapNotNull { stored[it] }
  }

  override suspend fun all(): List<Chapter> = stored.values.toList()

  override suspend fun insert(chapter: Chapter) {
    inserts++
    stored[chapter.id] = chapter
  }
}
