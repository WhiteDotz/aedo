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
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProfileDirectoryTest {

  private val server = MockWebServer()
  private val sources = mockk<RemoteSourceRepo>()
  private val credentials = mockk<RemoteCredentials>()
  private val directory = ProfileDirectory(WebDavClient(OkHttpClient()), sources, credentials)
  private val requests = mutableListOf<String>()

  @Before
  fun start() {
    server.start()
    coEvery { credentials.get(any()) } returns null
    coEvery { sources.get("src1") } returns
      RemoteSource(id = "src1", label = "hp", baseUrl = server.url("/").toString(), username = null, addedAt = Instant.EPOCH)
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        requests += "${request.method} ${request.url.encodedPath}"
        return when (request.method) {
          "PROPFIND" -> MockResponse.Builder().code(207).body(
            multistatus("/sync/", listOf("/sync/ana/" to true, "/sync/luis/" to true, "/sync/x.json" to false)),
          ).build()
          "MKCOL" -> MockResponse.Builder().code(201).build()
          else -> MockResponse.Builder().code(404).build()
        }
      }
    }
  }

  @After
  fun stop() = server.close()

  @Test
  fun `lists collections only`() = runTest {
    assertEquals(listOf("ana", "luis"), directory.list("src1"))
  }

  @Test
  fun `rejects names with slashes or blanks and creates the rest`() = runTest {
    assertFailsWith<IllegalArgumentException> { directory.create("src1", "a/b") }
    assertFailsWith<IllegalArgumentException> { directory.create("src1", "  ") }

    directory.create("src1", "ana")

    assertEquals(listOf("MKCOL /sync/ana/"), requests)
  }
}
