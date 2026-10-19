package voice.core.remote.url

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import voice.core.common.rootGraphAs
import voice.core.logging.api.Logger
import voice.core.remote.download.DownloadNotifications
import java.io.IOException

/** Runs [DirectUrlImporter] in the foreground, like a book download. */
public class UrlImportWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  @ContributesTo(AppScope::class)
  public interface Graph {
    public val directUrlImporter: DirectUrlImporter
    public val downloadNotifications: DownloadNotifications
  }

  private val graph: Graph by lazy { rootGraphAs<Graph>() }

  override suspend fun getForegroundInfo(): ForegroundInfo = graph.downloadNotifications.foregroundInfo(id, title(), null)

  override suspend fun doWork(): Result {
    val url = inputData.getString(KEY_URL)?.toHttpUrlOrNull() ?: return Result.failure()
    setForeground(graph.downloadNotifications.foregroundInfo(id, title(), null))
    return try {
      val folder = graph.directUrlImporter.import(url)
      Logger.d("Imported $url into $folder")
      Result.success()
    } catch (e: CancellationException) {
      throw e
    } catch (e: UnsupportedFileException) {
      Logger.w(e, "Not an audiobook url")
      Result.failure(workDataOf(KEY_ERROR to (e.message ?: "unsupported")))
    } catch (e: IOException) {
      Logger.w(e, "Importing $url failed (attempt $runAttemptCount)")
      if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure(workDataOf(KEY_ERROR to (e.message ?: "io")))
    }
  }

  private fun title(): String = inputData.getString(KEY_URL)?.toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotEmpty() } ?: "URL"

  public companion object {
    public const val KEY_URL: String = "url"
    public const val KEY_ERROR: String = "error"
    private const val MAX_ATTEMPTS = 3

    public fun inputData(url: String): Data = workDataOf(KEY_URL to url)
  }
}
