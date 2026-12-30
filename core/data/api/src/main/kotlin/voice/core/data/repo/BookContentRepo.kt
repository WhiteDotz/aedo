package voice.core.data.repo

import kotlinx.coroutines.flow.Flow
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.ChapterId
import java.time.Instant

public interface BookContentRepo {
  public fun flow(): Flow<List<BookContent>>

  @IgnorableReturnValue
  public suspend fun all(): List<BookContent>
  public fun flow(id: BookId): Flow<BookContent?>

  public suspend fun get(id: BookId): BookContent?

  public suspend fun setAllInactiveExcept(ids: List<BookId>)

  public suspend fun put(content: BookContent)

  /** Atomically updates the latest row so scanners and user edits cannot overwrite each other. */
  @IgnorableReturnValue
  public suspend fun update(
    id: BookId,
    transform: (BookContent) -> BookContent,
  ): BookContent? {
    val current = get(id) ?: return null
    val updated = transform(current)
    if (updated != current) put(updated)
    return updated
  }

  /**
   * Fast path for playback progress: updates only the current chapter, position and last-played
   * timestamp when [currentChapter] belongs to the book. Returns false when the book is missing or
   * the chapter is not part of it, leaving the row untouched.
   */
  @IgnorableReturnValue
  public suspend fun updateProgress(
    id: BookId,
    currentChapter: ChapterId,
    positionInChapter: Long,
    lastPlayedAt: Instant,
  ): Boolean {
    val current = get(id) ?: return false
    if (currentChapter !in current.chapters) return false
    val updated = update(id) { content ->
      content.copy(
        currentChapter = currentChapter,
        positionInChapter = positionInChapter,
        lastPlayedAt = lastPlayedAt,
      )
    }
    return updated != null
  }

  /** Re-read the backing store into the in-memory cache (used after an out-of-band restore). */
  public suspend fun invalidateCache()
}

public suspend inline fun BookContentRepo.getOrPut(
  id: BookId,
  defaultValue: () -> BookContent,
): BookContent {
  return get(id) ?: defaultValue().also { put(it) }
}
