package voice.core.foldersync

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.RemoteCredentials
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import voice.core.remote.webdav.WebDavException
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebDavSyncStoreTest {

  private val server = MockWebServer()
  private val sources = mockk<RemoteSourceRepo>()
  private val credentials = mockk<RemoteCredentials>()
  private val store = WebDavSyncStore(WebDavClient(OkHttpClient()), sources, credentials)
  private val scope = SyncScope.Remote("src1", "ana")
  private val requests = mutableListOf<String>()

  @Before
  fun start() {
    server.start()
    coEvery { credentials.get("src1") } returns WebDavCredentials("casa", "pw")
    coEvery { sources.get("src1") } returns
      RemoteSource(id = "src1", label = "hp", baseUrl = server.url("/").toString(), username = "casa", addedAt = Instant.EPOCH)
  }

  @After
  fun stop() = server.close()

  private fun serve(handler: (RecordedRequest) -> MockResponse?) {
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        requests += "${request.method} ${request.url.encodedPath}"
        return handler(request) ?: MockResponse.Builder().code(404).build()
      }
    }
  }

  @Test
  fun `reads every device file under the profile and skips invalid json`() = runTest {
    serve { request ->
      when (request.method to request.url.encodedPath) {
        "PROPFIND" to "/sync/ana/" -> MockResponse.Builder().code(207).body(
          multistatus(
            "/sync/ana/",
            listOf(
              "/sync/ana/sync-a.json" to false,
              "/sync/ana/sync-b.json" to false,
              "/sync/ana/notes.txt" to false,
            ),
          ),
        ).build()
        "GET" to "/sync/ana/sync-a.json" -> MockResponse.Builder().code(200).body("""{"books":{}}""").build()
        "GET" to "/sync/ana/sync-b.json" -> MockResponse.Builder().code(200).body("{").build()
        else -> null
      }
    }

    val files = store.read(scope)

    assertEquals(mapOf("sync-a.json" to SyncFile(books = emptyMap())), files)
  }

  @Test
  fun `write creates the profile collection then puts the file`() = runTest {
    serve { request ->
      when (request.method) {
        "MKCOL" -> MockResponse.Builder().code(201).build()
        "PUT" -> MockResponse.Builder().code(201).build()
        else -> null
      }
    }

    store.write(scope, "sync-dev.json", SyncFile(books = emptyMap(), label = "ana · Pixel"))

    assertEquals(listOf("MKCOL /sync/ana/", "PUT /sync/ana/sync-dev.json"), requests)
  }

  @Test
  fun `read throws when the server rejects or cannot be reached, and gives an empty map when the profile has no files yet`() = runTest {
    serve { MockResponse.Builder().code(401).build() }
    val rejected = runCatching { store.read(scope) }.exceptionOrNull()
    assertEquals(401, (rejected as? WebDavException)?.code)

    serve { MockResponse.Builder().code(404).build() }
    assertEquals(emptyMap(), store.read(scope))

    server.close()
    assertTrue(runCatching { store.read(scope) }.exceptionOrNull() is IOException)
  }
}
