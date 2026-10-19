package voice.core.remote

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import voice.core.data.remote.RemoteSource
import voice.core.remote.MultiStatusFixtures.Entry
import voice.core.remote.MultiStatusFixtures.multistatus
import voice.core.remote.webdav.WebDavClient
import java.time.Instant

class RemoteLibraryCrawlerTest {

  private val server = MockWebServer()
  private val crawler = RemoteLibraryCrawler(WebDavClient(OkHttpClient()))

  private val tunel = "/audiolibros/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/"
  private val vacia = "/audiolibros/Vacia/"
  private val oculta = "/audiolibros/.sync/"

  @Before
  fun start() {
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val body = when (request.url.encodedPath) {
          "/audiolibros/" -> multistatus(
            "/audiolibros/",
            listOf(
              Entry(tunel, collection = true),
              Entry(vacia, collection = true),
              Entry(oculta, collection = true),
              Entry("/audiolibros/Suelto%20%5BB0X%5D.mp3", collection = false, size = 7),
              Entry("/audiolibros/notas.txt", collection = false, size = 3),
            ),
          )
          tunel -> multistatus(
            tunel,
            listOf(
              Entry("${tunel}El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D.m4b", collection = false, size = 240_045_484),
              Entry("${tunel}cover.jpg", collection = false, size = 1_000),
              Entry("${tunel}info.pdf", collection = false, size = 10),
            ),
          )
          vacia -> multistatus(vacia, listOf(Entry("${vacia}readme.txt", collection = false, size = 1)))
          else -> return MockResponse.Builder().code(404).build()
        }
        return MockResponse.Builder().code(207).body(body).build()
      }
    }
    server.start()
  }

  @After
  fun stop() = server.close()

  private fun source() = RemoteSource(
    id = "src1",
    label = "hp",
    baseUrl = server.url("/").toString(),
    username = null,
    addedAt = Instant.EPOCH,
  )

  @Test
  fun `a folder with an m4b becomes a book with one file and its cover`() = runTest {
    val book = crawler.crawl(source(), credentials = null).single { it.relativePath == "El túnel [B0DNNQXDDM]" }

    book.displayName shouldBe "El túnel"
    book.files.single().name shouldBe "El túnel [B0DNNQXDDM].m4b"
    book.files.single().sizeBytes shouldBe 240_045_484L
    book.coverPath shouldBe "cover.jpg"
  }

  @Test
  fun `a top level audio file is a single file book without cover`() = runTest {
    val book = crawler.crawl(source(), credentials = null).single { it.relativePath == "Suelto [B0X].mp3" }

    book.displayName shouldBe "Suelto"
    book.files.single().sizeBytes shouldBe 7L
    book.coverPath.shouldBeNull()
  }

  @Test
  fun `folders without audio, hidden entries and loose non audio files are skipped`() = runTest {
    crawler.crawl(source(), credentials = null).map { it.relativePath } shouldContainExactlyInAnyOrder listOf(
      "El túnel [B0DNNQXDDM]",
      "Suelto [B0X].mp3",
    )
  }
}
