package voice.core.remote

import dev.zacsweers.metro.Inject
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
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
) {

  @IgnorableReturnValue
  public suspend fun refresh(sourceId: String): RefreshResult {
    val source = sources.get(sourceId) ?: return RefreshResult.Unreachable("unknown source $sourceId")
    return try {
      val crawled = crawler.crawl(source, credentials.get(sourceId))
      books.replaceAll(sourceId, crawled)
      RefreshResult.Ok(books = crawled.size)
    } catch (e: WebDavException) {
      Logger.w(e, "Refreshing $sourceId failed")
      if (e.code == 401) RefreshResult.Unauthorized else RefreshResult.Unreachable(e.message ?: "HTTP ${e.code}")
    } catch (e: IOException) {
      Logger.w(e, "Refreshing $sourceId failed")
      RefreshResult.Unreachable(e.message ?: e.javaClass.simpleName)
    }
  }
}
