package voice.core.remote.download

import android.content.Context
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import kotlinx.coroutines.CancellationException
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
import voice.core.remote.RemoteCredentials
import voice.core.remote.libraryUrl
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.io.IOException

/**
 * Downloads every file of one remote book into the downloads root, keeping the server's names and sizes, then
 * asks the scanner to pick the book up. Retries transient failures up to [MAX_ATTEMPTS] times.
 */
public class BookDownloadWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  @ContributesTo(AppScope::class)
  public interface Graph {
    public val downloadsRoot: DownloadsRoot
    public val remoteBookRepo: RemoteBookRepo
    public val remoteSourceRepo: RemoteSourceRepo
    public val remoteCredentials: RemoteCredentials
    public val fileDownloader: FileDownloader
    public val mediaScanTrigger: MediaScanTrigger
    public val downloadNotifications: DownloadNotifications
  }

  private val graph: Graph by lazy { rootGraphAs<Graph>() }

  override suspend fun getForegroundInfo(): ForegroundInfo {
    return graph.downloadNotifications.foregroundInfo(id, inputData.getString(KEY_PATH).orEmpty(), null)
  }

  override suspend fun doWork(): Result {
    val sourceId = inputData.getString(KEY_SOURCE) ?: return Result.failure()
    val relativePath = inputData.getString(KEY_PATH) ?: return Result.failure()
    return BookDownload(graph).run(
      workId = id,
      sourceId = sourceId,
      relativePath = relativePath,
      attempt = runAttemptCount,
      hooks = object : BookDownload.Hooks {
        override suspend fun foreground(info: ForegroundInfo) = setForeground(info)

        override fun progress(data: Data) {
          setProgressAsync(data)
        }
      },
    )
  }

  public companion object {
    public const val KEY_SOURCE: String = "sourceId"
    public const val KEY_PATH: String = "relativePath"
    public const val KEY_BYTES: String = "bytes"
    public const val KEY_TOTAL: String = "total"

    public fun inputData(
      sourceId: String,
      relativePath: String,
    ): Data = workDataOf(KEY_SOURCE to sourceId, KEY_PATH to relativePath)

    /** Reads the progress a running worker published, if it has. */
    public fun progress(data: Data): DownloadProgress? {
      if (!data.hasKeyWithValueOfType(KEY_TOTAL, Long::class.java)) return null
      val sourceId = data.getString(KEY_SOURCE) ?: return null
      val relativePath = data.getString(KEY_PATH) ?: return null
      return DownloadProgress(sourceId, relativePath, bytes = data.getLong(KEY_BYTES, 0), total = data.getLong(KEY_TOTAL, 0))
    }
  }
}
