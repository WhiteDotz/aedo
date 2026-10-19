package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.flow.Flow
import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.repo.internals.dao.RemoteDao

@ContributesBinding(AppScope::class)
public class RemoteBookRepoImpl
internal constructor(private val dao: RemoteDao) : RemoteBookRepo {

  override fun flow(sourceId: String?): Flow<List<RemoteBook>> {
    return if (sourceId == null) dao.allBooksFlow() else dao.booksFlow(sourceId)
  }

  override suspend fun get(
    sourceId: String,
    relativePath: String,
  ): RemoteBook? = dao.book(sourceId, relativePath)

  override suspend fun getByBookId(bookId: BookId): RemoteBook? = dao.bookByBookId(bookId)

  override suspend fun replaceAll(
    sourceId: String,
    books: List<RemoteBook>,
  ) {
    val known = dao.books(sourceId).associateBy { it.relativePath }
    val merged = books.map { book ->
      val previous = known[book.relativePath] ?: return@map book
      book.copy(state = previous.state, bookId = previous.bookId)
    }
    val gone = known.values
      .filter { it.relativePath !in books.map(RemoteBook::relativePath) && it.state != DownloadState.Downloaded }
      .map { it.relativePath }
    if (merged.isNotEmpty()) dao.putBooks(merged)
    if (gone.isNotEmpty()) dao.deleteBooks(sourceId, gone)
  }

  override suspend fun setState(
    sourceId: String,
    relativePath: String,
    state: DownloadState,
    bookId: BookId?,
  ) {
    dao.setState(sourceId, relativePath, state, bookId)
  }
}
