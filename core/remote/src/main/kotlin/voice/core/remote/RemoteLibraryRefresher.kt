package voice.core.remote

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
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
import kotlin.time.Duration.Companion.seconds

public sealed interface RefreshResult {
  public data class Ok(val books: Int) : RefreshResult

  public data object Unauthorized : RefreshResult

  public data class Unreachable(val message: String) : RefreshResult
}

public sealed interface RefreshAllResult {
  public data object NoSources : RefreshAllResult

  public data class Ok(val books: Int) : RefreshAllResult

  public data class Error(val result: RefreshResult) : RefreshAllResult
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

  /**
   * Refreshes every configured remote source through [refresh], so the library and the Remote Sources
   * screen share a single refresh code path. Returns [RefreshAllResult.NoSources] without touching
   * the network when no remote sources exist.
   */
  public suspend fun refreshAll(): RefreshAllResult {
    val configured = sources.all()
    if (configured.isEmpty()) return RefreshAllResult.NoSources
    var totalBooks = 0
    var firstFailure: RefreshResult? = null
    for (source in configured) {
      when (val result = refresh(source.id)) {
        is RefreshResult.Ok -> totalBooks += result.books
        RefreshResult.Unauthorized,
        is RefreshResult.Unreachable,
        -> if (firstFailure == null) firstFailure = result
      }
    }
    return firstFailure?.let { RefreshAllResult.Error(it) } ?: RefreshAllResult.Ok(totalBooks)
  }

  @IgnorableReturnValue
  public suspend fun refresh(sourceId: String): RefreshResult {
    val source = sources.get(sourceId) ?: return RefreshResult.Unreachable("unknown source $sourceId")
    return try {
      val credential = credentials.get(sourceId)
      val crawled = crawler.crawl(source, credential)
      // before the rows land: the library re-reads the covers when it sees the new list, and an empty cache then
      // would leave every server book without artwork until something else happened to change the database.
      // Bounded: artwork is a bonus, the list is the product — a cover that stalls must never leave the library
      // showing the previous night's books.
      withTimeoutOrNull(COVER_PHASE_TIMEOUT) { fetchCovers(source, crawled, credential) }
        ?: Logger.w("Covers of $sourceId took longer than $COVER_PHASE_TIMEOUT — storing the list without the rest")
      books.replaceAll(sourceId, crawled)
      forgetMissingDownloads(sourceId)
      RefreshResult.Ok(books = crawled.size)
    } catch (e: WebDavException) {
      Logger.w(e, "Refreshing $sourceId failed")
      if (e.code == 401) RefreshResult.Unauthorized else RefreshResult.Unreachable(e.message ?: "HTTP ${e.code}")
    } catch (e: IOException) {
      Logger.w(e, "Refreshing $sourceId failed")
      RefreshResult.Unreachable(e.message ?: e.javaClass.simpleName)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // A name the URL builder rejects, a malformed listing: anything that is not an IO failure used
      // to kill the refresh silently, leaving the library on yesterday's list with no message.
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

/** Artwork is best effort: past this, the library stores what it crawled. */
private val COVER_PHASE_TIMEOUT = 45.seconds
