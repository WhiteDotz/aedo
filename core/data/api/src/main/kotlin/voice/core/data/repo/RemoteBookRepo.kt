package voice.core.data.repo

import kotlinx.coroutines.flow.Flow
import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook

public interface RemoteBookRepo {
  /** Every remote book, or only [sourceId]'s. */
  public fun flow(sourceId: String? = null): Flow<List<RemoteBook>>

  public suspend fun get(
    sourceId: String,
    relativePath: String,
  ): RemoteBook?

  /** The remote book a downloaded library book came from, if any. */
  public suspend fun getByBookId(bookId: BookId): RemoteBook?

  /**
   * What the server lists now. Books already known keep their [RemoteBook.state] and [RemoteBook.bookId];
   * books gone from the server are dropped unless they are downloaded.
   */
  public suspend fun replaceAll(
    sourceId: String,
    books: List<RemoteBook>,
  )

  public suspend fun setState(
    sourceId: String,
    relativePath: String,
    state: DownloadState,
    bookId: BookId? = null,
  )
}
