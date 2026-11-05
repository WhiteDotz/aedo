package voice.core.remote.download

import androidx.core.net.toUri
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import voice.core.data.BookId
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.logging.api.Logger
import voice.core.remote.libraryUrl
import voice.core.remote.webdav.WebDavCredentials
import java.io.File
import java.io.IOException
import java.util.UUID

/** The work of [BookDownloadWorker], apart from what only a worker can do (see [Hooks]), so it can run under a test. */
internal class BookDownload(private val graph: BookDownloadWorker.Graph) {

  interface Hooks {
    suspend fun foreground(info: ForegroundInfo)

    fun progress(data: Data)
  }

  suspend fun run(
    workId: UUID,
    sourceId: String,
    relativePath: String,
    attempt: Int,
    hooks: Hooks,
  ): ListenableWorker.Result {
    val book = graph.remoteBookRepo.get(sourceId, relativePath) ?: return ListenableWorker.Result.failure()
    val source = graph.remoteSourceRepo.get(sourceId) ?: return ListenableWorker.Result.failure()
    val credentials = graph.remoteCredentials.get(sourceId)
    val destination = graph.downloadsRoot.destination(book)

    try {
      hooks.foreground(graph.downloadNotifications.foregroundInfo(workId, book.displayName, null))
    } catch (e: IllegalStateException) {
      // Android 12+ refuses a foreground service started from the background (a Wi-Fi-only download that had to wait)
      Logger.w(e, "No foreground service for the download of $relativePath; going on without it")
    }
    graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Downloading, null)
    return try {
      downloadFiles(book, source.libraryUrl(), credentials, destination, hooks)
      graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Downloaded, BookId(destination.toUri()))
      graph.mediaScanTrigger.scan(restartIfScanning = true)
      DownloadProgressBus.clear(sourceId, relativePath)
      ListenableWorker.Result.success()
    } catch (e: CancellationException) {
      DownloadProgressBus.clear(sourceId, relativePath)
      throw e
    } catch (e: IOException) {
      Logger.w(e, "Downloading $relativePath failed (attempt $attempt)")
      if (attempt + 1 < MAX_ATTEMPTS) {
        DownloadProgressBus.clear(sourceId, relativePath)
        ListenableWorker.Result.retry()
      } else {
        DownloadProgressBus.clear(sourceId, relativePath)
        graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Failed, null)
        ListenableWorker.Result.failure()
      }
    } catch (e: Exception) {
      // anything else would end the work with the card stuck on "downloading"
      Logger.w(e, "Downloading $relativePath failed")
      DownloadProgressBus.clear(sourceId, relativePath)
      graph.remoteBookRepo.setState(sourceId, relativePath, DownloadState.Failed, null)
      ListenableWorker.Result.failure()
    }
  }

  private suspend fun downloadFiles(
    book: RemoteBook,
    libraryUrl: HttpUrl,
    credentials: WebDavCredentials?,
    destination: File,
    hooks: Hooks,
  ) {
    val total = book.files.sumOf { it.sizeBytes }
    DownloadProgressBus.publish(DownloadProgress(book.sourceId, book.relativePath, bytes = 0, total = total))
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
          DownloadProgressBus.publish(
            DownloadProgress(book.sourceId, book.relativePath, bytes = done + bytes, total = total),
          )
          hooks.progress(
            workDataOf(
              BookDownloadWorker.KEY_SOURCE to book.sourceId,
              BookDownloadWorker.KEY_PATH to book.relativePath,
              BookDownloadWorker.KEY_BYTES to done + bytes,
              BookDownloadWorker.KEY_TOTAL to total,
            ),
          )
        }
      }
      done += file.sizeBytes
    }
  }

  private companion object {
    const val MAX_ATTEMPTS = 3
    const val PROGRESS_INTERVAL_MS = 1_000L
  }
}
