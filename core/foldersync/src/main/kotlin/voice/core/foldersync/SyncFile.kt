package voice.core.foldersync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import voice.core.data.Bookmark
import java.util.UUID

/**
 * What one device knows about its books, in `.voice/sync-<device>.json` inside a library folder. Books are known by
 * their [voice.core.data.syncKey], because their ids differ on every device.
 */
/**
 * @param label how the device introduces itself ("ana · Pixel 7"), for the "taken over from" notice
 */
@Serializable
data class SyncFile(
  val books: Map<String, SyncedBook>,
  val label: String? = null,
)

/**
 * Every part has its own time, so an app that doesn't know a part yet never overwrites it.
 *
 * @param deletedBookmarks when each bookmark was deleted, by its id, so another device doesn't bring it back
 * @param sessions this device's own listening sessions, keyed `<device>:<local id>`; append-only, never merged in
 */
@Serializable
data class SyncedBook(
  val place: SyncedPlace? = null,
  val name: SyncedText? = null,
  val bookmarks: Map<
    @Serializable(with = UuidAsString::class)
    UUID,
    SyncedBookmark,
    > = emptyMap(),
  val deletedBookmarks: Map<
    @Serializable(with = UuidAsString::class)
    UUID,
    Long,
    > = emptyMap(),
  val sessions: Map<String, SyncedSession> = emptyMap(),
)

/**
 * @param file the index of the audio file in the book
 * @param position the position in that file, in ms
 * @param playedAt when the book was last played, in ms since the epoch
 */
@Serializable
data class SyncedPlace(
  val file: Int,
  val position: Long,
  val speed: Float,
  val playedAt: Long,
)

/**
 * @param value what the listener entered, or null for the value from the files
 * @param changedAt when the listener changed it, in ms since the epoch
 */
@Serializable
data class SyncedText(
  val value: String?,
  val changedAt: Long,
)

/**
 * @param file the index of the audio file in the book
 * @param time the position in that file, in ms
 * @param endTime the end of a clip's range in the same file, in ms; null for a point bookmark
 * @param note free text the listener attached
 * @param changedAt when the listener added or last changed it, in ms since the epoch
 */
@Serializable
data class SyncedBookmark(
  val file: Int,
  val time: Long,
  val title: String? = null,
  val kind: Bookmark.Kind = Bookmark.Kind.Note,
  val endTime: Long? = null,
  val note: String? = null,
  val addedAt: Long,
  val changedAt: Long,
)

private val json = Json {
  ignoreUnknownKeys = true
  // a bookmark kind this version doesn't know yet reads as a note
  coerceInputValues = true
}

fun SyncFile.encode(): String = json.encodeToString(this)

// a sync tool can leave a file half-written
fun parseSyncFile(text: String): SyncFile? = try {
  json.decodeFromString<SyncFile>(text)
} catch (_: IllegalArgumentException) {
  null
}

/**
 * One listening session, for stats on another device or on the server (Ada).
 *
 * @param file the index of the audio file where it started, [endFile] where it ended
 * @param startedAt and [endedAt] in ms since the epoch, [durationMs] what was really listened
 */
@Serializable
data class SyncedSession(
  val file: Int,
  val startedAt: Long,
  val endedAt: Long,
  val durationMs: Long,
  val startPosition: Long,
  val endPosition: Long,
  val endFile: Int?,
)
