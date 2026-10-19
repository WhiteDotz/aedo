package voice.core.remote.webdav

import java.io.IOException

/** A WebDAV request that the server answered with a non-success status. */
public class WebDavException(
  public val code: Int,
  message: String,
) : IOException("HTTP $code: $message")
