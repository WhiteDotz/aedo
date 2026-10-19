package voice.core.data.remote

import androidx.room.Entity
import voice.core.data.BookId
import java.time.Instant

/**
 * A book as seen on a remote source, downloaded or not.
 *
 * @param relativePath the book's folder name, or the file name for a single-file book, under the library path
 * @param coverPath a sibling image inside the folder, if any
 * @param bookId the library book once downloaded and scanned
 */
@Entity(tableName = "remote_book", primaryKeys = ["sourceId", "relativePath"])
public data class RemoteBook(
  val sourceId: String,
  val relativePath: String,
  val displayName: String,
  val files: List<RemoteFile>,
  val coverPath: String?,
  val state: DownloadState = DownloadState.NotDownloaded,
  val bookId: BookId? = null,
  val seenAt: Instant,
)
