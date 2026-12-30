package voice.core.remote.url

import dev.zacsweers.metro.Inject
import okhttp3.HttpUrl
import voice.core.data.folders.DownloadsRoot
import voice.core.logging.api.Logger
import voice.core.remote.download.FileDownloader
import voice.core.remote.webdav.WebDavClient
import voice.core.scanner.MediaScanTrigger
import java.io.File

/**
 * Pulls one audiobook from a plain url into `<root>/urls/<name>/`: a single audio file, or a zip whose audio
 * files are unpacked there. The folder is a book for the scanner like any other download.
 */
@Inject
public class DirectUrlImporter(
  private val client: WebDavClient,
  private val downloader: FileDownloader,
  private val downloadsRoot: DownloadsRoot,
  private val scanTrigger: MediaScanTrigger,
) {

  /** The book folder, once the files are in place and a scan was requested. */
  @IgnorableReturnValue
  public suspend fun import(
    url: HttpUrl,
    onProgress: (bytes: Long) -> Unit = {},
  ): File {
    val (name, size) = client.get(url, credentials = null).use { response ->
      val name = FileNames.fromResponse(url, response.header("Content-Disposition"))
      name to response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
    }
    val folder = File(downloadsRoot.urlsDir(), name.substringBeforeLast('.'))
    val target = File(folder, name)
    try {
      downloader.download(url, credentials = null, target = target, expectedSize = size, onProgress = onProgress)
      if (name.endsWith(".zip", ignoreCase = true)) {
        val unpacked = ZipExtractor.extractAudio(target, folder)
        if (!target.delete()) Logger.w("Could not delete the downloaded archive after unpacking ${unpacked.size} files")
      }
    } catch (e: Throwable) {
      target.delete()
      File("${target.path}.part").delete()
      throw e
    }
    scanTrigger.scan(restartIfScanning = true)
    return folder
  }
}
