package voice.core.remote.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Progress of the running downloads, published by the worker itself.
 *
 * WorkManager also carries progress, but its flow is a LiveData of a joined table and on at least one device it
 * never delivered an update: the files grew on disk while every card sat at "Descargando 0 %". The worker already
 * runs inside this process, so a plain state flow is both simpler and reliable.
 */
public object DownloadProgressBus {

  private val _progress = MutableStateFlow<Map<Pair<String, String>, DownloadProgress>>(emptyMap())
  public val progress: StateFlow<Map<Pair<String, String>, DownloadProgress>> = _progress.asStateFlow()

  public fun publish(progress: DownloadProgress) {
    val key = progress.sourceId to progress.relativePath
    _progress.update { it + (key to progress) }
  }

  public fun clear(
    sourceId: String,
    relativePath: String,
  ) {
    val key = sourceId to relativePath
    _progress.update { it - key }
  }
}
