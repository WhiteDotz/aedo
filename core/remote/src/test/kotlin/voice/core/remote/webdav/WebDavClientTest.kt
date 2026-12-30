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
  fun `get throws WebDavException with the server status for every error code`() = runTest {
    listOf(403, 404, 416, 500).forEach { code ->
      server.enqueue(MockResponse.Builder().code(code).build())

      val error = shouldThrow<WebDavException> { client.get(server.url("/a.m4b"), credentials) }

      error.code shouldBe code
    }
    repeat(4) {
      server.takeRequest().method shouldBe "GET"
    }
  }

  @Test
  fun `get follows a redirect to the file`() = runTest {
    server.enqueue(
      MockResponse.Builder()
        .code(302)
        .addHeader("Location", server.url("/final.m4b").toString())
        .build(),
    )
    server.enqueue(MockResponse.Builder().code(200).body("data").build())

    client.get(server.url("/old.m4b"), credentials).use { response ->
      response.code shouldBe 200
      response.body.string() shouldBe "data"
    }

    server.takeRequest().let { first ->
      first.method shouldBe "GET"
      first.target shouldBe "/old.m4b"
    }
    server.takeRequest().let { second ->
      second.method shouldBe "GET"
      second.target shouldBe "/final.m4b"
    }
  }

  @Test
  fun `get treats a redirect without a location as a non-200 error`() = runTest {
    server.enqueue(MockResponse.Builder().code(302).build())

    val error = shouldThrow<WebDavException> { client.get(server.url("/old.m4b"), credentials) }

    error.code shouldBe 302
  }

  @Test
  fun `get without credentials sends no Authorization header`() = runTest {
    server.enqueue(MockResponse.Builder().code(200).body("data").build())

    client.get(server.url("/a.m4b"), null).use { response ->
      response.code shouldBe 200
    }

    server.takeRequest().headers["Authorization"].shouldBeNull()
  }

  @Test
  fun `getRange sends an inclusive range and accepts 206`() = runTest {
    server.enqueue(MockResponse.Builder().code(206).body("cd").build())

    client.getRange(server.url("/a.m4b"), null, from = 2, to = 3).use { response ->
      response.code shouldBe 206
      response.body.string() shouldBe "cd"
    }

    server.takeRequest().let { request ->
      request.method shouldBe "GET"
      request.headers["Range"] shouldBe "bytes=2-3"
      request.headers["Authorization"].shouldBeNull()
    }
  }

  @Test
  fun `getRange throws WebDavException with the server status for error responses`() = runTest {
    listOf(416, 500).forEach { code ->
      server.enqueue(MockResponse.Builder().code(code).build())

      val error = shouldThrow<WebDavException> { client.getRange(server.url("/a.m4b"), credentials, from = 0, to = 9) }

      error.code shouldBe code
    }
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
