package voice.core.remote.download

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavException
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class FileDownloaderTest {

  @get:Rule
  val folder = TemporaryFolder()

  private val server = MockWebServer()
  private val downloader = FileDownloader(WebDavClient(OkHttpClient()))
  private val body = "abcdefghij"

  @Before
  fun start() = server.start()

  @After
  fun stop() = server.close()

  private fun target(name: String = "El túnel [B0DNNQXDDM].m4b") = File(folder.root, name)

  @Test
  fun `writes the exact bytes to a file with the decoded name`() = runTest {
    server.enqueue(MockResponse.Builder().code(200).body(body).build())
    val target = target()
    val progress = mutableListOf<Long>()

    downloader.download(server.url("/El%20t%C3%BAnel.m4b"), null, target, expectedSize = body.length.toLong()) { progress += it }

    target.readText() shouldBe body
    target.name shouldBe "El túnel [B0DNNQXDDM].m4b"
    File(target.path + ".part").exists().shouldBeFalse()
    progress.last() shouldBe body.length.toLong()
  }

  @Test
  fun `resumes from the part file with a Range header`() = runTest {
    val target = target()
    File(target.path + ".part").writeText(body.take(4))
    server.enqueue(MockResponse.Builder().code(206).body(body.drop(4)).build())

    downloader.download(server.url("/a.m4b"), null, target, expectedSize = body.length.toLong())

    server.takeRequest().headers["Range"] shouldBe "bytes=4-"
    target.readText() shouldBe body
  }

  @Test
  fun `restarts when the server ignores the range`() = runTest {
    val target = target()
    File(target.path + ".part").writeText(body.take(4))
    server.enqueue(MockResponse.Builder().code(200).body(body).build())

    downloader.download(server.url("/a.m4b"), null, target, expectedSize = body.length.toLong())

    target.readText() shouldBe body
  }

  @Test
  fun `keeps the part and throws on size mismatch`() = runTest {
    val target = target()
    server.enqueue(MockResponse.Builder().code(200).body(body).build())
    val expected = body.length.toLong() + 1

    val error = shouldThrow<SizeMismatchException> {
      downloader.download(server.url("/a.m4b"), null, target, expectedSize = expected)
    }

    error.expected shouldBe expected
    error.actual shouldBe body.length.toLong()
    File(target.path + ".part").exists().shouldBeTrue()
    target.exists().shouldBeFalse()
  }

  @Test
  fun `without an expected size the file is accepted as served`() = runTest {
    val target = target()
    server.enqueue(MockResponse.Builder().code(200).body(body).build())

    downloader.download(server.url("/a.m4b"), null, target, expectedSize = null)

    target.readText() shouldBe body
  }

  @Test
  fun `an oversized body is rejected and its part file is removed`() = runTest {
    val target = target()
    server.enqueue(MockResponse.Builder().code(200).body(body).build())

    val error = shouldThrow<DownloadTooLargeException> {
      downloader.download(server.url("/a.m4b"), null, target, expectedSize = null, maxBytes = 5)
    }

    error.limitBytes shouldBe 5
    File(target.path + ".part").exists().shouldBeFalse()
    target.exists().shouldBeFalse()
  }

  @Test
  fun `an expected size over the cap is rejected before requesting the body`() = runTest {
    val target = target()
    File(target.path + ".part").writeText("old")

    shouldThrow<DownloadTooLargeException> {
      downloader.download(server.url("/a.m4b"), null, target, expectedSize = 100, maxBytes = 50)
    }

    File(target.path + ".part").exists().shouldBeFalse()
  }

  @Test
  fun `server error leaves neither the target nor a part file`() = runTest {
    server.enqueue(MockResponse.Builder().code(404).build())
    val target = target()

    val error = shouldThrow<WebDavException> {
      downloader.download(server.url("/missing.m4b"), null, target, expectedSize = body.length.toLong())
    }

    error.code shouldBe 404
    target.exists().shouldBeFalse()
    File(target.path + ".part").exists().shouldBeFalse()
  }

  @Test
  fun `a response timeout fails without creating the target or part`() = runTest {
    server.enqueue(
      MockResponse.Builder()
        .code(200)
        .body(body)
        .headersDelay(1, TimeUnit.SECONDS)
        .build(),
    )
    val shortTimeoutClient = OkHttpClient.Builder()
      .readTimeout(150, TimeUnit.MILLISECONDS)
      .retryOnConnectionFailure(false)
      .build()
    val target = target("timeout.m4b")

    shouldThrow<IOException> {
      FileDownloader(WebDavClient(shortTimeoutClient))
        .download(server.url("/slow.m4b"), null, target, expectedSize = body.length.toLong())
    }

    target.exists().shouldBeFalse()
    File(target.path + ".part").exists().shouldBeFalse()
  }

  @Test
  fun `cancelling stops the transfer and leaves only the part file`() = runTest {
    val target = target()
    val part = File(target.path + ".part")
    val big = "x".repeat(4 * 1024 * 1024)
    server.enqueue(
      MockResponse.Builder()
        .code(200)
        .body(big)
        .throttleBody(64 * 1024, 50, TimeUnit.MILLISECONDS)
        .build(),
    )

    val job = launch(Dispatchers.IO) { downloader.download(server.url("/a.m4b"), null, target, expectedSize = big.length.toLong()) }
    withContext(Dispatchers.IO) {
      while (part.length() == 0L) Thread.sleep(10)
    }
    job.cancelAndJoin()

    target.exists().shouldBeFalse()
    part.length() shouldBeLessThan big.length.toLong()
  }
}
