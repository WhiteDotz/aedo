package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import voice.core.data.Book
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.logging.api.Logger
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class BookRepositoryImpl(
  private val chapterRepo: ChapterRepoImpl,
  private val contentRepo: BookContentRepo,
) : BookRepository {

  private var warmedUp = false
  private val mutex = Mutex()

  // A 1 Hz progress write changes one BookContent; reuse the already-built Book for every other
  // entry instead of re-mapping the whole library and re-reading every chapter on each emission.
  private val booksByContent = ConcurrentHashMap<BookId, CachedBook>()

  private suspend fun warmUp() {
    if (warmedUp) return
    mutex.withLock {
      if (warmedUp) return@withLock
      val chapters = contentRepo.all()
        .filter { it.isActive }
        .flatMap { it.chapters }
      chapterRepo.warmup(chapters)
      warmedUp = true
    }
  }

  override fun flow(): Flow<List<Book>> {
    return contentRepo.flow()
      .map { contents ->
        contents.filter { it.isActive }
          .mapNotNull { content ->
            content.cachedBook()
          }
      }
  }

  override suspend fun all(): List<Book> {
    return contentRepo.all()
      .filter { it.isActive }
      .mapNotNull { it.cachedBook() }
  }

  override fun flow(id: BookId): Flow<Book?> {
    return contentRepo.flow(id)
      .map { it?.cachedBook() }
  }

  override suspend fun get(id: BookId): Book? {
    return contentRepo.get(id)?.cachedBook()
  }

  override suspend fun updateBook(
    id: BookId,
    update: (BookContent) -> BookContent,
  ) {
    mutex.withLock {
      contentRepo.update(id, update)
    }
  }

  override suspend fun updateProgress(
    id: BookId,
    currentChapter: ChapterId,
    positionInChapter: Long,
    lastPlayedAt: Instant,
  ): Boolean {
    return mutex.withLock {
      contentRepo.updateProgress(id, currentChapter, positionInChapter, lastPlayedAt)
    }
  }

  private suspend fun BookContent.cachedBook(): Book? {
    val cached = booksByContent[id]
    if (cached != null && cached.content == this) return cached.book
    val book = book() ?: return null
    booksByContent[id] = CachedBook(this, book)
    return book
  }

  private suspend fun BookContent.book(): Book? {
    warmUp()
    return Book(
      content = this,
      chapters = chapters.map { chapterId ->
        val chapter = chapterRepo.get(chapterId)
        if (chapter == null) {
          Logger.w("Missing chapter with id=$chapterId for $this")
          return null
        }
        chapter
      },
    )
  }
}

private data class CachedBook(
  val content: BookContent,
  val book: Book,
)
