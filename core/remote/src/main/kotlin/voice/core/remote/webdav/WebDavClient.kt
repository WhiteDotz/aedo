package voice.core.remote.webdav

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import org.xml.sax.SAXException
import java.io.IOException
import javax.xml.parsers.ParserConfigurationException

/**
 * The few WebDAV verbs the app needs: list a collection, read and write small files, create a collection, and
 * stream a file from an offset. Nothing here knows about books.
 */
@Inject
public class WebDavClient(private val okHttpClient: OkHttpClient) {

  /** The children of the collection at [url] (`PROPFIND`, `Depth: 1`), the collection itself excluded. */
  public suspend fun list(
    url: HttpUrl,
    credentials: WebDavCredentials?,
  ): List<DavEntry> = withContext(Dispatchers.IO) {
    val request = request(url, credentials)
      .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
      .header("Depth", "1")
      .build()
    okHttpClient.newCall(request).executeAsync().use { response ->
      response.requireSuccess("PROPFIND")
      val body = response.readBodyLimited(MAX_LIST_BYTES, "PROPFIND")
      try {
        MultiStatusParser.parse(body, url)
      } catch (e: SAXException) {
        // a captive portal, a proxy error page or a server that is not WebDAV: an IOException like any other failure
        throw IOException("Not a WebDAV answer from $url: ${e.message}", e)
      } catch (e: ParserConfigurationException) {
        throw IOException("Can't parse the answer from $url: ${e.message}", e)
      }
    }
  }

  /** What "test connection" tells the listener about [url]. Never throws. */
  @IgnorableReturnValue
  public suspend fun probe(
    url: HttpUrl,
    credentials: WebDavCredentials?,
  ): ProbeResult = try {
    ProbeResult.Ok(entries = list(url, credentials).size)
  } catch (e: WebDavException) {
    when (e.code) {
      401 -> ProbeResult.Unauthorized
      404 -> ProbeResult.NotFound
      else -> ProbeResult.Unreachable(e.message ?: "HTTP ${e.code}")
    }
  } catch (e: IOException) {
    ProbeResult.Unreachable(e.message ?: e.javaClass.simpleName)
  }

  /**
   * Streams the file at [url], from [fromByte] on when it is positive (`Range` header). The caller closes the
   * response; a server that ignores the range answers 200 with the whole file, which the caller must handle.
   */
  public suspend fun get(
    url: HttpUrl,
    credentials: WebDavCredentials?,
    fromByte: Long = 0,
  ): Response = withContext(Dispatchers.IO) {
    val request = request(url, credentials)
      .get()
      .apply { if (fromByte > 0) header("Range", "bytes=$fromByte-") }
      .build()
    val response = okHttpClient.newCall(request).executeAsync()
    if (response.code != 200 && response.code != 206) {
      response.close()
      throw WebDavException(response.code, "GET $url")
    }
    response
  }

  /** Bytes [from]..[to] of the file at [url] (`Range`), the caller closes the response. */
  public suspend fun getRange(
    url: HttpUrl,
    credentials: WebDavCredentials?,
    from: Long,
    to: Long,
  ): Response = withContext(Dispatchers.IO) {
    val request = request(url, credentials)
      .get()
      .header("Range", "bytes=$from-$to")
      .build()
    val response = okHttpClient.newCall(request).executeAsync()
    if (response.code != 200 && response.code != 206) {
      response.close()
      throw WebDavException(response.code, "GET $url")
    }
    response
  }

  /** The text at [url], or null when the server has no such file (404). */
  public suspend fun getText(
    url: HttpUrl,
    credentials: WebDavCredentials?,
  ): String? = withContext(Dispatchers.IO) {
    okHttpClient.newCall(request(url, credentials).get().build()).executeAsync().use { response ->
      if (response.code == 404) return@withContext null
      response.requireSuccess("GET")
      response.readBodyLimited(MAX_TEXT_BYTES, "GET")
    }
  }

  public suspend fun put(
    url: HttpUrl,
    credentials: WebDavCredentials?,
    bytes: ByteArray,
    contentType: String = "application/json",
  ): Unit = withContext(Dispatchers.IO) {
    val request = request(url, credentials).put(bytes.toRequestBody(contentType.toMediaType())).build()
    okHttpClient.newCall(request).executeAsync().use { it.requireSuccess("PUT") }
  }

  /** Creates the collection at [url]; one that already exists (405) is fine. */
  public suspend fun mkcol(
    url: HttpUrl,
    credentials: WebDavCredentials?,
  ): Unit = withContext(Dispatchers.IO) {
    val request = request(url, credentials).method("MKCOL", null).build()
    okHttpClient.newCall(request).executeAsync().use { response ->
      if (response.code == 405) return@withContext
      response.requireSuccess("MKCOL")
    }
  }

  private fun request(
    url: HttpUrl,
    credentials: WebDavCredentials?,
  ): Request.Builder = Request.Builder()
    .url(url)
    .apply { if (credentials != null) header("Authorization", Credentials.basic(credentials.username, credentials.password)) }

  private fun Response.requireSuccess(verb: String) {
    if (!isSuccessful) throw WebDavException(code, "$verb ${request.url}")
  }

  private fun Response.readBodyLimited(
    limitBytes: Long,
    verb: String,
  ): String {
    val declared = body.contentLength()
    if (declared > limitBytes) throw IOException("$verb response is too large")
    val bytes = body.byteStream().use { input ->
      val output = java.io.ByteArrayOutputStream()
      val buffer = ByteArray(16 * 1024)
      var total = 0L
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > limitBytes) throw IOException("$verb response is too large")
        output.write(buffer, 0, read)
      }
      output.toByteArray()
    }
    return bytes.decodeToString()
  }

  public companion object {
    public const val MAX_LIST_BYTES: Long = 8L * 1024 * 1024
    public const val MAX_TEXT_BYTES: Long = 1L * 1024 * 1024
    private val XML = "application/xml; charset=utf-8".toMediaType()
    private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>""" +
      """<D:propfind xmlns:D="DAV:"><D:prop><D:displayname/><D:resourcetype/><D:getcontentlength/><D:getlastmodified/></D:prop></D:propfind>"""
  }
}
