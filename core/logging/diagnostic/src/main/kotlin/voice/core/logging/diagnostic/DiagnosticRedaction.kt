package voice.core.logging.diagnostic

/**
 * The single redaction layer for the diagnostic log: applied before an entry is persisted and again
 * before it is displayed, copied or shared, so old entries written by an earlier version are also
 * sanitized. URLs keep only scheme and host; SAF/file paths, search queries, book metadata and
 * credential-like values are replaced by placeholders so the log stays useful without carrying
 * private data.
 */
object DiagnosticRedaction {

  fun redact(text: String): String {
    if (text.isEmpty()) return text
    var result = text
    result = URL_REGEX.replace(result) { match -> redactUrl(match.value) }
    result = CONTENT_URI_REGEX.replace(result, "<saf>")
    result = FILE_URI_REGEX.replace(result, "<archivo>")
    result = FILE_PATH_REGEX.replace(result, "<ruta>")
    result = PLAYING_BOOK_REGEX.replace(result, "Libro en reproducción: <libro>")
    result = VOICE_SEARCH_REGEX.replace(result, "VoiceSearch(<búsqueda>)")
    result = AUTHORIZATION_REGEX.replace(result) { match -> "${match.groupValues[1]}: <redactado>" }
    result = BEARER_REGEX.replace(result) { match -> "${match.groupValues[1]} <redactado>" }
    result = SENSITIVE_VALUE_REGEX.replace(result) { match ->
      "${match.groupValues[1]}${match.groupValues[2]}<redactado>"
    }
    return result
  }

  private fun redactUrl(rawUrl: String): String {
    val separator = rawUrl.indexOf("://")
    if (separator <= 0) return "<url>"
    val scheme = rawUrl.substring(0, separator).lowercase()
    if (scheme != "http" && scheme != "https") return "<url>"
    val authority = rawUrl.substring(separator + 3)
      .substringBefore('/')
      .substringBefore('?')
      .substringBefore('#')
    // Drop userinfo, port, path, query and fragment: only scheme and host remain.
    val hostAndPort = authority.substringAfterLast('@')
    if (hostAndPort.isBlank()) return "$scheme://<host>"
    val host = if (hostAndPort.startsWith("[")) {
      hostAndPort.substringBefore(']') + "]"
    } else {
      hostAndPort.substringBefore(':')
    }
    return "$scheme://$host"
  }

  private val URL_REGEX = Regex("""(?i)\bhttps?://[^\s"'<>()]+""")
  private val CONTENT_URI_REGEX = Regex("""(?i)\bcontent://[^\s"'<>|,\)]+""")
  private val FILE_URI_REGEX = Regex("""(?i)\bfile://[^\s"'<>|,\)]*""")
  private val FILE_PATH_REGEX = Regex(
    """(?<![\w:/])/(?:data|storage|sdcard|mnt|home|tmp|var|etc|system|proc|opt|usr|run)/[^\n,;"'<>|()]+""",
  )
  private val PLAYING_BOOK_REGEX = Regex("""Libro en reproducción:[^\n]*""")
  private val VOICE_SEARCH_REGEX = Regex("""VoiceSearch\([^)\n]*\)""")
  private val AUTHORIZATION_REGEX = Regex("""(?i)\b(authorization)\s*[:=]\s*(?:basic|bearer)\s+\S+""")
  private val BEARER_REGEX = Regex("""(?i)\b(bearer)\s+[A-Za-z0-9._~+/-]+=*""")
  private val SENSITIVE_VALUE_REGEX = Regex(
    """(?i)\b(access_token|refresh_token|password|passwd|pass|token|secret|api_key|apikey|""" +
      """signature|sig|authorization|username|user|query|search|q|title|author|artist|album|""" +
      """genre|narrator|series|mediaid|chapterid|bookid|sourceid|deviceid|device|""" +
      """relativepath|relpath|filename|file_name|name|path|file|uri|folder|book|id)""" +
      """\s*([=:])\s*("[^"\n]*"|'[^'\n]*'|[^\n)\]]+)""",
  )
}
