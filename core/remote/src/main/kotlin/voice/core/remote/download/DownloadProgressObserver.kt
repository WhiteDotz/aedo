package voice.core.remote.download

import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Live progress of every running book download, keyed by `sourceId to relativePath`. */
@Inject
public class DownloadProgressObserver(private val workManager: WorkManager) {

  public fun flow(): Flow<Map<Pair<String, String>, DownloadProgress>> {
    return workManager.getWorkInfosByTagFlow(DownloadScheduler.TAG).map { infos ->
      infos
        .filter { it.state == WorkInfo.State.RUNNING }
        .mapNotNull { BookDownloadWorker.progress(it.progress) }
        .associateBy { it.sourceId to it.relativePath }
    }
  }
}
