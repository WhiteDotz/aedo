package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.repo.internals.dao.ChapterDao
import voice.core.data.runForMaxSqlVariableNumber

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class ChapterRepoImpl(private val dao: ChapterDao) : ChapterRepo {

  // Access-order LRU: a read promotes the entry, and a miss only evicts the single oldest entry.
  // The previous `if (size > 1000) clear()` wiped every chapter at once, forcing the whole library
  // back through Room on the next BookRepository emission.
  private val cacheMutex = Mutex()
  private val cache = object : LinkedHashMap<ChapterId, Chapter?>(MAX_CACHE_ENTRIES, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ChapterId, Chapter?>): Boolean {
      return size > MAX_CACHE_ENTRIES
    }
  }

  override suspend fun get(id: ChapterId): Chapter? = cacheMutex.withLock {
    if (cache.containsKey(id)) {
      cache[id]
    } else {
      val chapter = dao.chapter(id)
      // Do not cache a miss: the scanner or a test can insert the chapter moments later, and a
      // negative entry would make the book permanently look like it has a missing chapter.
      if (chapter != null) cache[id] = chapter
      chapter
    }
  }

  internal suspend fun warmup(ids: List<ChapterId>) {
    cacheMutex.withLock {
      val missing = ids.filterNot { it in cache }.distinct()
      missing
        .runForMaxSqlVariableNumber {
          dao.chapters(it)
        }
        .forEach { cache[it.id] = it }
    }
  }

  override suspend fun put(chapter: Chapter) {
    dao.insert(chapter)
    cacheMutex.withLock {
      cache[chapter.id] = chapter
    }
  }
}

private const val MAX_CACHE_ENTRIES = 1000
