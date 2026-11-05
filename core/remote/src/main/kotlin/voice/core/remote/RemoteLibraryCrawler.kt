package voice.core.remote

import dev.zacsweers.metro.Inject
import voice.core.data.isSupportedAudioFileName
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.remote.webdav.DavEntry
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import java.time.Instant

/**
 * Lists `<library>/` and one level below it: every sub-collection with audio files is a book, every loose audio
 * file is a single-file book, hidden entries and collections without audio are skipped. Throws what
 * [WebDavClient] throws; the caller decides what that means.
 */
@Inject
public class RemoteLibraryCrawler(private val client: WebDavClient) {

  public suspend fun crawl(
    source: RemoteSource,
    credentials: WebDavCredentials?,
  ): List<RemoteBook> {
    val now = Instant.now()
    return client.list(source.libraryUrl(), credentials)
      .filterNot { it.isHidden() }
      .mapNotNull { entry ->
        if (entry.isCollection) {
          folderBook(source, entry, client.list(entry.url, credentials), now)
        } else if (isSupportedAudioFileName(entry.name)) {
          RemoteBook(
            sourceId = source.id,
            relativePath = entry.name,
            displayName = RemoteNames.displayName(entry.name),
            files = listOf(entry.toRemoteFile()),
            coverPath = null,
            seenAt = now,
          )
        } else {
          null
        }
      }
  }

  private fun folderBook(
    source: RemoteSource,
    folder: DavEntry,
    children: List<DavEntry>,
    now: Instant,
  ): RemoteBook? {
    val visible = children.filterNot { it.isHidden() || it.isCollection }
    val audio = visible.filter { isSupportedAudioFileName(it.name) }.sortedBy { it.name }
    if (audio.isEmpty()) return null
    val cover = visible.firstOrNull { it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS }
    return RemoteBook(
      sourceId = source.id,
      relativePath = folder.name,
      displayName = RemoteNames.displayName(folder.name),
      files = audio.map { it.toRemoteFile() },
      coverPath = cover?.name,
      coverVersion = cover?.version(),
      seenAt = now,
    )
  }

  /** Changes whenever the artwork does, so the cached cover can be told apart from the old one. */
  private fun DavEntry.version(): String? {
    if (sizeBytes == null && modifiedAt == null) return null
    return "${sizeBytes ?: 0}-${modifiedAt?.toEpochMilli() ?: 0}"
  }

  private fun DavEntry.isHidden(): Boolean = name.startsWith(".")

  private fun DavEntry.toRemoteFile() = RemoteFile(name = name, sizeBytes = sizeBytes ?: 0, modifiedAt = modifiedAt?.toEpochMilli())

  private companion object {
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
  }
}
