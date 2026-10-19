package voice.core.foldersync

import android.net.Uri
import android.provider.DocumentsContract
import voice.core.data.Book
import voice.core.data.ChapterId
import voice.core.data.syncKey
import java.time.Instant
import kotlin.math.abs

internal data class KeyedBook(
  val key: String,
  val book: Book,
)

/**
 * The books from [folder] that another device can recognize.
 */
internal fun List<Book>.keyedIn(folder: Uri): List<KeyedBook> {
  val tree = folder.tree() ?: return emptyList()
  return mapNotNull { book ->
    if (book.id.toUri().tree() != tree) return@mapNotNull null
    book.chapters.syncKey()?.let { KeyedBook(it, book) }
  }
}

/**
 * The books that live under one of the download [roots] (`file://` uris), keyed for the remote scope.
 */
internal fun List<Book>.keyedUnder(roots: List<Uri>): List<KeyedBook> {
  val rootPaths = roots.filter { it.scheme == "file" }.mapNotNull { it.path?.trimEnd('/') }
  if (rootPaths.isEmpty()) return emptyList()
  return mapNotNull { book ->
    val uri = book.id.toUri()
    if (uri.scheme != "file") return@mapNotNull null
    val path = uri.path ?: return@mapNotNull null
    if (rootPaths.none { path == it || path.startsWith("$it/") }) return@mapNotNull null
    book.chapters.syncKey()?.let { KeyedBook(it, book) }
  }
}

// a single file added on its own has a document uri, not a tree uri
private fun Uri.tree(): Pair<String?, String>? = if (DocumentsContract.isTreeUri(this)) {
  authority to DocumentsContract.getTreeDocumentId(this)
} else {
  null
}

data class TakenOverPosition(
  val chapterId: ChapterId,
  val positionInChapter: Long,
  val playedAt: Instant,
)

/**
 * Where [remote] moves this book to, or null if it was played here since, is at the same place, or claims a
 * time more than a day ahead of this device's clock (a wrong clock elsewhere would win forever).
 */
internal fun Book.positionFrom(
  remote: SyncedPlace,
  now: Long,
): TakenOverPosition? {
  if (remote.playedAt <= content.lastPlayedAt.toEpochMilli()) return null
  if (remote.playedAt > now + MAX_FUTURE_SKEW_MS) return null
  val chapter = chapters.getOrNull(remote.file) ?: return null
  val position = remote.position.coerceIn(0, chapter.duration)
  // taking over a place seeks, which makes it newer here, so a small difference would go back and forth
  val samePlace = chapter.id == content.currentChapter && abs(position - content.positionInChapter) <= SAME_PLACE_MS
  if (samePlace) return null
  return TakenOverPosition(
    chapterId = chapter.id,
    positionInChapter = position,
    playedAt = Instant.ofEpochMilli(remote.playedAt),
  )
}

/** A device whose clock is far ahead must not win every merge: its places are ignored until its time comes. */
internal fun SyncFile.withoutFuturePlaces(now: Long): SyncFile = copy(
  books = books.mapValues { (_, book) ->
    if ((book.place?.playedAt ?: 0L) > now + MAX_FUTURE_SKEW_MS) book.copy(place = null) else book
  },
)

private const val SAME_PLACE_MS = 1500
private const val MAX_FUTURE_SKEW_MS = 24 * 60 * 60 * 1000L
