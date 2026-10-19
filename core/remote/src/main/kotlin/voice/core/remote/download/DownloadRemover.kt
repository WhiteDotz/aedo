package voice.core.remote.download

import dev.zacsweers.metro.Inject
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.repo.RemoteBookRepo
import voice.core.scanner.MediaScanTrigger

/** Deletes a downloaded book's files; its progress stays in the database and in the sidecar. */
@Inject
public class DownloadRemover(
  private val downloadsRoot: DownloadsRoot,
  private val books: RemoteBookRepo,
  private val scanTrigger: MediaScanTrigger,
) {

  public suspend fun remove(
    sourceId: String,
    relativePath: String,
  ) {
    val book = books.get(sourceId, relativePath)
    val destination = book?.let { downloadsRoot.destination(it) } ?: downloadsRoot.sourceDir(sourceId).resolve(relativePath)
    destination.deleteRecursively()
    books.setState(sourceId, relativePath, DownloadState.NotDownloaded, null)
    scanTrigger.scan(restartIfScanning = true)
  }
}
