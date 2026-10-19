package voice.core.remote.download

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Downloads one file into place, resuming a `.part` left by an earlier attempt with a `Range` request. The target
 * only appears once every byte is there and, when the server said how many, the count matches.
 */
@Inject
public class FileDownloader(private val client: WebDavClient) {

  public suspend fun download(
    url: HttpUrl,
    credentials: WebDavCredentials?,
    target: File,
    expectedSize: Long?,
    onProgress: (bytes: Long) -> Unit = {},
  ): Unit = withContext(Dispatchers.IO) {
    target.parentFile?.mkdirs()
    val part = File(target.path + ".part")
    var have = if (part.exists()) part.length() else 0L
    if (expectedSize != null && have > expectedSize) {
      // more than the whole file: something else wrote here, start over
      part.delete()
      have = 0
    }
    if (expectedSize == null || have < expectedSize) {
      client.get(url, credentials, fromByte = have).use { response ->
        val resumed = response.code == 206 && have > 0
        if (!resumed) have = 0
        FileOutputStream(part, resumed).use { out ->
          response.body.byteStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
              // a cancelled download must stop here, not after the whole file has arrived and been renamed into place
              ensureActive()
              val read = input.read(buffer)
              if (read < 0) break
              out.write(buffer, 0, read)
              have += read
              onProgress(have)
            }
          }
        }
      }
    }
    val actual = part.length()
    if (expectedSize != null && actual != expectedSize) throw SizeMismatchException(expected = expectedSize, actual = actual)
    if (target.exists() && !target.delete()) throw IOException("Can't replace ${target.name}")
    if (!part.renameTo(target)) throw IOException("Can't move ${part.name} into place")
    onProgress(actual)
  }

  private companion object {
    const val BUFFER_SIZE = 256 * 1024
  }
}
