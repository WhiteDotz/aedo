package voice.features.bookOverview.overview

import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.ui.ImmutableFile
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/** A book that lives on a server and is not downloaded (yet): shown as a cloud card in the library. */
data class RemoteItemState(
  val sourceId: String,
  val relativePath: String,
  val state: DownloadState,
  /** 0..1 while downloading, null otherwise. */
  val progress: Float?,
)

private const val REMOTE_SCHEME = "remote"

/** `remote://<sourceId>/<encoded relativePath>`: never collides with a file or SAF uri. */
fun remoteBookId(
  sourceId: String,
  relativePath: String,
): BookId = BookId("$REMOTE_SCHEME://${encode(sourceId)}/${encode(relativePath)}")

fun BookId.isRemoteItem(): Boolean = value.startsWith("$REMOTE_SCHEME://")

/** `sourceId to relativePath` of a remote item id, or null for a real book. */
fun BookId.remoteItemKey(): Pair<String, String>? {
  if (!isRemoteItem()) return null
  val rest = value.removePrefix("$REMOTE_SCHEME://")
  val slash = rest.indexOf('/')
  if (slash <= 0) return null
  return decode(rest.substring(0, slash)) to decode(rest.substring(slash + 1))
}

// java.net, not android.net.Uri: the id is opaque, and this way it works in plain JVM tests too
private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")

internal fun RemoteBook.toItemViewState(
  progress: Float?,
  cover: File?,
): BookOverviewItemViewState = BookOverviewItemViewState(
  name = displayName,
  author = null,
  // the artwork cached from the server: the same card once the audio is downloaded, only the badge differs
  cover = cover?.let(::ImmutableFile),
  progress = 0f,
  id = remoteBookId(sourceId, relativePath),
  remainingTime = "",
  remote = RemoteItemState(sourceId, relativePath, state, progress),
)
