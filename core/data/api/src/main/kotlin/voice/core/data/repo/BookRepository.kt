package voice.core.data.repo

import kotlinx.coroutines.flow.Flow
import voice.core.data.Book
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import java.time.Instant

public interface BookRepository {

  public fun flow(): Flow<List<Book>>

  public suspend fun all(): List<Book>

  public fun flow(id: BookId): Flow<Book?>

  public suspend fun get(id: BookId): Book?

  public suspend fun updateBook(
    id: BookId,
    update: (BookContent) -> BookContent,
  )

  /**
   * Targeted progress write for the playback position loop. Implementations backed by a database
   * should override this so a one-second save does not rewrite the whole book row.
   */
  @IgnorableReturnValue
  public suspend fun updateProgress(
    id: BookId,
    currentChapter: ChapterId,
    positionInChapter: Long,
    lastPlayedAt: Instant,
  ): Boolean {
    var updated = false
    updateBook(id) { content ->
      if (currentChapter in content.chapters) {
        updated = true
        content.copy(
          currentChapter = currentChapter,
          positionInChapter = positionInChapter,
          lastPlayedAt = lastPlayedAt,
        )
      } else {
        content
      }
    }
    return updated
  }
}
