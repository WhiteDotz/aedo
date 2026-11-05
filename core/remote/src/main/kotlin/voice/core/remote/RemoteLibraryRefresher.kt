package voice.core.remote

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
import voice.core.remote.download.destination
import voice.core.remote.webdav.WebDavCredentials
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
  private val covers: RemoteCoverCache,
) {

  @IgnorableReturnValue
  public suspend fun refresh(sourceId: String): RefreshResult {
    val source = sources.get(sourceId) ?: return RefreshResult.Unreachable("unknown source $sourceId")
    return try {
      val credential = credentials.get(sourceId)
      val crawled = crawler.crawl(source, credential)
      // before the rows land: the library re-reads the covers when it sees the new list, and an empty cache then
      // would leave every server book without artwork until something else happened to change the database
      fetchCovers(source, crawled, credential)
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

  /**
   * Brings the artwork of every book that has one, so the library shows a cover before the audio is downloaded.
   * A downloaded book already carries the cover the scanner read from it. Bounded: a slow server must not turn a
   * refresh into dozens of parallel requests.
   */
  private suspend fun fetchCovers(
    source: RemoteSource,
    books: List<RemoteBook>,
    credentials: WebDavCredentials?,
  ): Unit = coroutineScope {
    val limit = Semaphore(COVER_FETCHES_AT_ONCE)
    covers.prune(source.id, books)
    books.filter { it.state != DownloadState.Downloaded }
      .map { book ->
        launch {
          // a missing cover is not a failed refresh: the card keeps its default figure
          limit.withPermit { covers.fetch(source, book, credentials) }
        }
      }
      .joinAll()
  }

  /** A download whose files went away (deleted over USB, restored from a backup without them) is offered again. */
  private suspend fun forgetMissingDownloads(sourceId: String) {
    books.flow(sourceId).first()
      .filter { it.state == DownloadState.Downloaded && !downloadsRoot.destination(it).exists() }
      .forEach { books.setState(sourceId, it.relativePath, DownloadState.NotDownloaded, null) }
  }

  private companion object {
    const val COVER_FETCHES_AT_ONCE = 4
  }
}
