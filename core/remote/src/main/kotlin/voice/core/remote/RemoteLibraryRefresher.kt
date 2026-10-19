package voice.core.remote

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
import voice.core.remote.download.destination
import voice.core.remote.webdav.WebDavException
import java.io.IOException

public sealed interface RefreshResult {
  public data class Ok(val books: Int) : RefreshResult

  public data object Unauthorized : RefreshResult

  public data class Unreachable(val message: String) : RefreshResult
}

/** Re-lists a source and stores the result; a failure leaves the books already known untouched. */
@Inject
public class RemoteLibraryRefresher(
  private val sources: RemoteSourceRepo,
  private val books: RemoteBookRepo,
  private val crawler: RemoteLibraryCrawler,
  private val credentials: RemoteCredentials,
  private val downloadsRoot: DownloadsRoot,
) {

  @IgnorableReturnValue
  public suspend fun refresh(sourceId: String): RefreshResult {
    val source = sources.get(sourceId) ?: return RefreshResult.Unreachable("unknown source $sourceId")
    return try {
      val crawled = crawler.crawl(source, credentials.get(sourceId))
      books.replaceAll(sourceId, crawled)
      forgetMissingDownloads(sourceId)
      RefreshResult.Ok(books = crawled.size)
    } catch (e: WebDavException) {
      Logger.w(e, "Refreshing $sourceId failed")
      if (e.code == 401) RefreshResult.Unauthorized else RefreshResult.Unreachable(e.message ?: "HTTP ${e.code}")
    } catch (e: IOException) {
      Logger.w(e, "Refreshing $sourceId failed")
      RefreshResult.Unreachable(e.message ?: e.javaClass.simpleName)
    }
  }

  /** A download whose files went away (deleted over USB, restored from a backup without them) is offered again. */
  private suspend fun forgetMissingDownloads(sourceId: String) {
    books.flow(sourceId).first()
      .filter { it.state == DownloadState.Downloaded && !downloadsRoot.destination(it).exists() }
      .forEach { books.setState(sourceId, it.relativePath, DownloadState.NotDownloaded, null) }
  }
}
