package voice.core.remote.webdav

/** The one household credential of a WebDAV source (basic auth). */
public data class WebDavCredentials(
  val username: String,
  val password: String,
) {
  override fun toString(): String = "WebDavCredentials(username=$username)"
}
