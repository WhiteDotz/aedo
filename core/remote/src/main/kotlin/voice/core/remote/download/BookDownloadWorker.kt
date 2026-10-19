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
    val book = graph.remoteBookRepo.get(sourceId, relativePath) ?: return Result.failure()
    val source = graph.remoteSourceRepo.get(sourceId) ?: return Result.failure()
    val credentials = graph.remoteCredentials.get(sourceId)
    val destination = graph.downloadsRoot.destination(book)

    setForeground(graph.downloadNotifications.foregroundInfo(id, book.displayName, null))
    graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Downloading, null)
    return try {
      downloadFiles(book, source.libraryUrl(), credentials, destination)
      graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Downloaded, BookId(destination.toUri()))
      graph.mediaScanTrigger.scan(restartIfScanning = true)
      Result.success()
    } catch (e: CancellationException) {
      throw e
    } catch (e: IOException) {
      Logger.w(e, "Downloading $relativePath failed (attempt $runAttemptCount)")
      if (runAttemptCount + 1 < MAX_ATTEMPTS) {
        Result.retry()
      } else {
        graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Failed, null)
        Result.failure()
      }
    }
  }

  private suspend fun downloadFiles(
    book: RemoteBook,
    libraryUrl: okhttp3.HttpUrl,
    credentials: voice.core.remote.webdav.WebDavCredentials?,
    destination: File,
  ) {
    val total = book.files.sumOf { it.sizeBytes }
    var done = 0L
    var lastShown = 0L
    for (file in book.files) {
      val url = libraryUrl.newBuilder()
        .apply { if (!book.isSingleFile()) addPathSegment(book.relativePath) }
        .addPathSegment(file.name)
        .build()
      val target = if (book.isSingleFile()) destination else File(destination, file.name)
      graph.fileDownloader.download(url, credentials, target, expectedSize = file.sizeBytes.takeIf { it > 0 }) { bytes ->
        val now = System.currentTimeMillis()
        if (now - lastShown > PROGRESS_INTERVAL_MS) {
          lastShown = now
          setProgressAsync(
            workDataOf(
              KEY_SOURCE to book.sourceId,
              KEY_PATH to book.relativePath,
              KEY_BYTES to done + bytes,
              KEY_TOTAL to total,
            ),
          )
        }
      }
      done += file.sizeBytes
    }
  }

  public companion object {
    public const val KEY_SOURCE: String = "sourceId"
    public const val KEY_PATH: String = "relativePath"
    public const val KEY_BYTES: String = "bytes"
    public const val KEY_TOTAL: String = "total"
    private const val MAX_ATTEMPTS = 3
    private const val PROGRESS_INTERVAL_MS = 1_000L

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
