package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.repo.internals.dao.BookContentDao
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class BookContentRepoImpl(private val dao: BookContentDao) : BookContentRepo {

  private val cacheMutex = Mutex()

  @Volatile
  private var cacheFilled = false

  // The list snapshot is what observers collect; byId is the O(1) lookup index used by single-book
  // flows and targeted updates so they never scan the library.
  private val cache = MutableStateFlow<List<BookContent>?>(null)
  private val byId = ConcurrentHashMap<BookId, BookContent>()
  private val indexById = HashMap<BookId, Int>()

  private suspend fun fillCache() {
    if (cacheFilled) return
    cacheMutex.withLock {
      if (cacheFilled) return@withLock
      rebuildCache(dao.all())
      cacheFilled = true
    }
  }

  private fun rebuildCache(contents: List<BookContent>) {
    byId.clear()
    indexById.clear()
    contents.forEachIndexed { index, content ->
      byId[content.id] = content
      indexById[content.id] = index
    }
    cache.value = contents
  }

  override fun flow(): Flow<List<BookContent>> {
    return cache.onStart { fillCache() }.filterNotNull()
  }

  override suspend fun all(): List<BookContent> {
    fillCache()
    return cache.value!!
  }

  override fun flow(id: BookId): Flow<BookContent?> {
    return cache.onStart { fillCache() }
      .filterNotNull()
      .map { byId[id] }
      .distinctUntilChanged()
  }

  override suspend fun get(id: BookId): BookContent? {
    fillCache()
    return byId[id]
  }

  override suspend fun setAllInactiveExcept(ids: List<BookId>) {
    fillCache()
    val active = ids.toSet()
    cacheMutex.withLock {
      val contents = cache.value!!.map { it.copy(isActive = it.id in active) }
      contents.forEach { dao.insert(it) }
      rebuildCache(contents)
    }
  }

  override suspend fun put(content: BookContent) {
    fillCache()
    cacheMutex.withLock {
      val contents = cache.value!!
      val index = indexById[content.id]
      val newContents = if (index == null) {
        ArrayList<BookContent>(contents.size + 1).apply {
          addAll(contents)
          add(content)
        }
      } else {
        ArrayList(contents).also { it[index] = content }
      }
      dao.insert(content)
      indexById[content.id] = index ?: contents.size
      byId[content.id] = content
      cache.value = newContents
    }
  }

  override suspend fun update(
    id: BookId,
    transform: (BookContent) -> BookContent,
  ): BookContent? {
    fillCache()
    return cacheMutex.withLock {
      val index = indexById[id] ?: return@withLock null
      val contents = cache.value!!
      val current = contents[index]
      val updated = transform(current)
      if (updated != current) {
        val newContents = ArrayList(contents).also { it[index] = updated }
        dao.insert(updated)
        byId[id] = updated
        cache.value = newContents
      }
      updated
    }
  }

  override suspend fun updateProgress(
    id: BookId,
    currentChapter: ChapterId,
    positionInChapter: Long,
    lastPlayedAt: Instant,
  ): Boolean {
    fillCache()
    return cacheMutex.withLock {
      val index = indexById[id] ?: return@withLock false
      val contents = cache.value!!
      val current = contents[index]
      if (currentChapter !in current.chapters) return@withLock false
      val updated = current.copy(
        currentChapter = currentChapter,
        positionInChapter = positionInChapter,
        lastPlayedAt = lastPlayedAt,
      )
      if (updated != current) {
        val rows = dao.updateProgress(
          bookId = id,
          currentChapter = currentChapter,
          positionInChapter = positionInChapter,
          lastPlayedAt = lastPlayedAt,
        )
        if (rows == 0) return@withLock false
        val newContents = ArrayList(contents).also { it[index] = updated }
        byId[id] = updated
        cache.value = newContents
      }
      true
    }
  }

  override suspend fun invalidateCache() {
    cacheMutex.withLock {
      rebuildCache(dao.all())
      cacheFilled = true
    }
  }
}
