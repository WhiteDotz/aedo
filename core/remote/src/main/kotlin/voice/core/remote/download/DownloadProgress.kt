package voice.core.remote.download

/** Progress of one book download, as the worker reports it (`WorkInfo.progress`). */
public data class DownloadProgress(
  val sourceId: String,
  val relativePath: String,
  val bytes: Long,
  val total: Long,
) {
  public val fraction: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
}
