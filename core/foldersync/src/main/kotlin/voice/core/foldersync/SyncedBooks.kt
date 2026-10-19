package voice.core.foldersync

import voice.core.data.Book
import voice.core.data.BookContent
import voice.core.data.BookId
import voice.core.data.Bookmark
import voice.core.data.ChapterId
import voice.core.data.ListeningSession
import java.time.Instant
import java.util.UUID

/**
 * What this device has to say about the copies of one book. A part keeps its time from [own], the entry this device
 * wrote last, unless it changed since.
 */
internal fun List<Book>.toSyncedBook(
  bookmarks: Map<ChapterId, List<Bookmark>>,
  sessions: Map<BookId, List<ListeningSession>>,
  deviceId: String,
  own: SyncedBook?,
  ownFileExists: Boolean,
  now: Long,
  placesSince: Long = 0,
): SyncedBook {
  val content = played()
  val ownSessions = flatMap { copy ->
    sessions[copy.id].orEmpty().mapNotNull { session -> copy.synced(session)?.let { "$deviceId:${session.id}" to it } }
  }.toMap()
  // the bookmarks of every copy, so playing another copy doesn't look like deleting them
  val localBookmarks = flatMap { copy ->
    copy.chapters.flatMapIndexed { file, chapter ->
      bookmarks[chapter.id].orEmpty().map { it.id.value to it.synced(file, own, now) }
    }
  }.toMap()
  val deletedNow = (own?.bookmarks.orEmpty().keys - localBookmarks.keys).associateWith { now }
  return SyncedBook(
    // progress from before a profile switch belongs to the previous profile
    place = content.place()?.takeIf { it.playedAt >= placesSince },
    name = content.syncedName(own?.name, ownFileExists, now),
    bookmarks = localBookmarks,
    deletedBookmarks = own?.deletedBookmarks.orEmpty() - localBookmarks.keys + deletedNow,
    sessions = ownSessions,
  )
}

private fun Book.synced(session: ListeningSession): SyncedSession? {
  val file = chapters.indexOfFirst { it.id == session.chapterId }.takeIf { it >= 0 } ?: return null
  return SyncedSession(
    file = file,
    startedAt = session.startedAt.toEpochMilli(),
    endedAt = session.endedAt.toEpochMilli(),
    durationMs = session.durationMs,
    startPosition = session.startPositionMs,
    endPosition = session.endPositionMs,
    endFile = session.endChapterId?.let { end -> chapters.indexOfFirst { it.id == end }.takeIf { it >= 0 } },
  )
}

// not a rename, but a device whose folder has another name would take it as one
internal fun SyncedBook.withoutFilesName(copies: List<Book>): SyncedBook {
  val filesName = copies.played().filesName
  return if (name?.value != null && name.value == filesName) copy(name = null) else this
}

private fun List<Book>.played(): BookContent = maxBy { it.content.lastPlayedAt }.content

private fun BookContent.place(): SyncedPlace? {
  if (lastPlayedAt == Instant.EPOCH) return null
  return SyncedPlace(
    file = currentChapterIndex,
    position = positionInChapter,
    speed = playbackSpeed,
    playedAt = lastPlayedAt.toEpochMilli(),
  )
}

private fun BookContent.syncedName(
  own: SyncedText?,
  ownFileExists: Boolean,
  now: Long,
): SyncedText? = when {
  // the files' name can come from a folder name that differs between devices, and a name equal to it isn't kept
  own != null -> if ((own.value ?: filesName) == name) own else SyncedText(customName, now)
  customName == null -> null
  // a name given before this device synced the folder loses against one changed since
  else -> SyncedText(customName, changedAt = if (ownFileExists) now else 0)
}

private fun Bookmark.synced(
  file: Int,
  own: SyncedBook?,
  now: Long,
): SyncedBookmark {
  val known = own?.bookmarks?.get(id.value)
  val synced = SyncedBookmark(
    file = file,
    time = time,
    title = title,
    kind = kind,
    endTime = endTime,
    note = note,
    addedAt = addedAt.toEpochMilli(),
    changedAt = known?.changedAt ?: addedAt.toEpochMilli(),
  )
  // undoing a delete brings back a bookmark this device wrote as deleted
  val changed = if (known != null) synced != known else own?.deletedBookmarks?.containsKey(id.value) == true
  return if (changed) synced.copy(changedAt = now) else synced
}

/**
 * Takes each part of [other] that changed later than this one.
 */
internal fun SyncedBook.with(other: SyncedBook): SyncedBook {
  val newerBookmarks = (other.bookmarks.keys + other.deletedBookmarks.keys)
    .filter { other.bookmarkChangedAt(it) > bookmarkChangedAt(it) }
    .toSet()
  return SyncedBook(
    place = newer(place, other.place) { it.playedAt },
    name = newer(name, other.name) { it.changedAt },
    bookmarks = bookmarks - newerBookmarks + other.bookmarks.filterKeys { it in newerBookmarks },
    deletedBookmarks = deletedBookmarks - newerBookmarks + other.deletedBookmarks.filterKeys { it in newerBookmarks },
    // each device writes only its own sessions; reading them back is for stats (v2), never for this file
    sessions = sessions,
  )
}

private fun SyncedBook.bookmarkChangedAt(id: UUID): Long {
  return bookmarks[id]?.changedAt ?: deletedBookmarks[id] ?: Long.MIN_VALUE
}

private inline fun <T : Any> newer(
  mine: T?,
  other: T?,
  time: (T) -> Long,
): T? = when {
  other == null -> mine
  mine == null || time(other) > time(mine) -> other
  else -> mine
}
