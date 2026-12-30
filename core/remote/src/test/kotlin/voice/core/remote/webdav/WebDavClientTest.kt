package voice.core.remote.webdav

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException

class WebDavClientTest {

  private val server = MockWebServer()
  private val client = WebDavClient(OkHttpClient())
  private val credentials = WebDavCredentials("casa", "secreto")

  private fun fixture(name: String): String = checkNotNull(javaClass.classLoader?.getResource(name)).readText()

  @Before
  fun start() = server.start()

  @After
  fun stop() = server.close()

  @Test
  fun `probe returns Unauthorized on 401 and sends basic auth when given`() = runTest {
    server.enqueue(MockResponse.Builder().code(401).build())

    val result = client.probe(server.url("/audiolibros/"), credentials)

    result shouldBe ProbeResult.Unauthorized
    server.takeRequest().headers["Authorization"].shouldNotBeNull() shouldStartWith "Basic "
  }

  @Test
  fun `probe counts the entries of a reachable collection`() = runTest {
    server.enqueue(MockResponse.Builder().code(207).body(fixture("multistatus-hacdias.xml")).build())

    client.probe(server.url("/audiolibros/"), credentials) shouldBe ProbeResult.Ok(entries = 2)
  }

  @Test
  fun `probe reports an unreachable server`() = runTest {
    val dead = server.url("/x/")
    server.close()

    client.probe(dead, null).shouldBeInstanceOf<ProbeResult.Unreachable>()
  }

  @Test
  fun `list sends PROPFIND with Depth 1`() = runTest {
    server.enqueue(MockResponse.Builder().code(207).body(fixture("multistatus-hacdias.xml")).build())

    val entries = client.list(server.url("/audiolibros/"), null)

    val request = server.takeRequest()
    request.method shouldBe "PROPFIND"
    request.headers["Depth"] shouldBe "1"
    entries.size shouldBe 2
  }

  @Test
  fun `get from a byte offset adds a Range header`() = runTest {
    server.enqueue(MockResponse.Builder().code(206).body("cd").build())

    client.get(server.url("/a.m4b"), null, fromByte = 2).use { response ->
      response.code shouldBe 206
    }

    server.takeRequest().headers["Range"] shouldBe "bytes=2-"
  }

  @Test
  fun `put throws WebDavException on 403`() = runTest {
    server.enqueue(MockResponse.Builder().code(403).build())

    val error = shouldThrow<WebDavException> { client.put(server.url("/audiolibros/x.json"), credentials, "{}".toByteArray()) }

    error.code shouldBe 403
    server.takeRequest().method shouldBe "PUT"
  }

  @Test
  fun `mkcol treats 405 as already existing but fails on 403`() = runTest {
    server.enqueue(MockResponse.Builder().code(405).build())
    server.enqueue(MockResponse.Builder().code(403).build())

    client.mkcol(server.url("/sync/ana/"), credentials)
    shouldThrow<WebDavException> { client.mkcol(server.url("/sync/ana/"), credentials) }

    server.takeRequest().method shouldBe "MKCOL"
  }

  @Test
  fun `getText returns null on 404 and the body otherwise`() = runTest {
    server.enqueue(MockResponse.Builder().code(404).build())
    server.enqueue(MockResponse.Builder().code(200).body("""{"books":{}}""").build())

    client.getText(server.url("/sync/ana/sync-x.json"), credentials).shouldBeNull()
    client.getText(server.url("/sync/ana/sync-x.json"), credentials) shouldBe """{"books":{}}"""
  }

  @Test
  fun `an oversized sync text response is rejected`() = runTest {
    server.enqueue(
      MockResponse.Builder()
        .code(200)
        .body("x".repeat((WebDavClient.MAX_TEXT_BYTES + 1).toInt()))
        .build(),
    )

    shouldThrow<IOException> { client.getText(server.url("/sync/sync-x.json"), credentials) }
  }

  @Test
  fun `an oversized PROPFIND response is rejected`() = runTest {
    server.enqueue(
      MockResponse.Builder()
        .code(207)
        .body("x".repeat((WebDavClient.MAX_LIST_BYTES + 1).toInt()))
        .build(),
    )

    shouldThrow<IOException> { client.list(server.url("/audiolibros/"), credentials) }
  }

  @Test
  fun `probe reports a server that answers html instead of xml as unreachable`() = runTest {
    server.enqueue(MockResponse.Builder().code(200).body(CAPTIVE_PORTAL).build())

    client.probe(server.url("/audiolibros/"), credentials).shouldBeInstanceOf<ProbeResult.Unreachable>()
  }

  @Test
  fun `list throws an IOException, not a parser error, on a body that is not xml`() = runTest {
    server.enqueue(MockResponse.Builder().code(207).body(CAPTIVE_PORTAL).build())

    shouldThrow<IOException> { client.list(server.url("/audiolibros/"), credentials) }
  }

  private companion object {
    const val CAPTIVE_PORTAL =
      """<!DOCTYPE html><html><head><meta charset="utf-8"><title>Sign in</title></head><body><p>Sign in to the network</body></html>"""
  }
}
