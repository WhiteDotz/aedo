package voice.core.remote.url

import okhttp3.HttpUrl
import voice.core.data.isSupportedAudioFileName
import java.net.URLDecoder

public class UnsupportedFileException(name: String) : IllegalArgumentException("Not an audiobook file: $name")

/** The file name a direct download should get, from `Content-Disposition` or the url, without any path parts. */
public object FileNames {

  private val filenameStar = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""")
  private val filenamePlain = Regex("""filename\s*=\s*"?([^";]+)"?""")

  public fun fromResponse(
    url: HttpUrl,
    contentDisposition: String?,
  ): String {
    val fromHeader = contentDisposition?.let { header ->
      filenameStar.find(header)?.groupValues?.get(1)?.let { URLDecoder.decode(it.trim(), "UTF-8") }
        ?: filenamePlain.find(header)?.groupValues?.get(1)?.trim()
    }
    val raw = fromHeader ?: url.pathSegments.lastOrNull { it.isNotEmpty() } ?: throw UnsupportedFileException(url.toString())
    val name = raw.substringAfterLast('/').substringAfterLast('\\').trim().trimStart('.')
    if (name.isEmpty() || !(isSupportedAudioFileName(name) || name.endsWith(".zip", ignoreCase = true))) {
      throw UnsupportedFileException(raw)
    }
    return name
  }
}
