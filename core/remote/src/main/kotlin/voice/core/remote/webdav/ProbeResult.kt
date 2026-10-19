package voice.core.remote.webdav

/** What "Probar conexión" learned about a source url. */
public sealed interface ProbeResult {
  public data class Ok(val entries: Int) : ProbeResult

  public data object Unauthorized : ProbeResult

  public data object NotFound : ProbeResult

  public data class Unreachable(val message: String) : ProbeResult
}
