package voice.core.remote.download

import androidx.datastore.core.DataStore
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import voice.core.data.remote.DownloadState
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.store.DownloadsOnlyUnmeteredStore

/** Queues one WorkManager job per book; a book already queued or downloading is left alone. */
@Inject
public class DownloadScheduler(
  private val workManager: WorkManager,
  @DownloadsOnlyUnmeteredStore
  private val onlyUnmetered: DataStore<Boolean>,
  private val books: RemoteBookRepo,
) {

  public suspend fun enqueue(
    sourceId: String,
    relativePath: String,
  ) {
    books.setState(sourceId, relativePath, DownloadState.Queued, null)
    val network = if (onlyUnmetered.data.first()) NetworkType.UNMETERED else NetworkType.CONNECTED
    val request = OneTimeWorkRequestBuilder<BookDownloadWorker>()
      .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
      .setInputData(BookDownloadWorker.inputData(sourceId, relativePath))
      .addTag(TAG)
      .build()
    workManager.enqueueUniqueWork(workName(sourceId, relativePath), ExistingWorkPolicy.KEEP, request)
  }

  public suspend fun cancel(
    sourceId: String,
    relativePath: String,
  ) {
    workManager.cancelUniqueWork(workName(sourceId, relativePath))
    books.setState(sourceId, relativePath, DownloadState.NotDownloaded, null)
  }

  public fun workName(
    sourceId: String,
    relativePath: String,
  ): String = "download:$sourceId:$relativePath"

  public companion object {
    public const val TAG: String = "audiolibros-download"
  }
}
