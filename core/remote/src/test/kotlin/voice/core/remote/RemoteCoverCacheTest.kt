package voice.core.remote

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The artwork the library shows for a book that is still on the server. */
@RunWith(AndroidJUnit4::class)
class RemoteCoverCacheTest {

  private val server = MockWebServer()
  private val sources = mockk<RemoteSourceRepo>()
  private val books = mockk<RemoteBookRepo>()
  private val credentials = mockk<RemoteCredentials>()
  private val cache = RemoteCoverCache(
    WebDavClient(OkHttpClient()),
    sources,
    books,
    credentials,
    ApplicationProvider.getApplicationContext(),
  )
  private lateinit var source: RemoteSource
  private val book = RemoteBook(
    sourceId = "src1",
    relativePath = "El túnel",
    displayName = "El túnel",
    files = listOf(RemoteFile("01.mp3", 10, null)),
    coverPath = "cover.jpg",
    coverVersion = "1000-1700000000000",
    seenAt = Instant.EPOCH,
  )
  private val requests = CopyOnWriteArrayList<RecordedRequest>()
  private var served = ByteArray(0)

  @Before
  fun start() {
    // a WebDAV server worth the name answers byte ranges, which is what reading art out of a container needs
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        requests += request
        val bytes = served
        val range = request.headers["Range"] ?: return MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()
        val match = REQUIRE_RANGE.find(range) ?: return MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()
        val from = match.groupValues[1].toInt().coerceAtMost(bytes.size)
        val to = match.groupValues[2].toIntOrNull()?.coerceAtMost(bytes.size - 1) ?: (bytes.size - 1)
        return MockResponse.Builder().code(206)
          .addHeader("Content-Range", "bytes $from-$to/${bytes.size}")
          .body(Buffer().write(bytes.copyOfRange(from, to + 1)))
          .build()
      }
    }
    server.start()
    source = RemoteSource(
      id = "src1",
      label = "hp",
      baseUrl = server.url("/").toString(),
      username = "casa",
      addedAt = Instant.EPOCH,
    )
    coEvery { credentials.get("src1") } returns WebDavCredentials("casa", "pw")
    coEvery { sources.all() } returns listOf(source)
    coEvery { books.flow("src1") } returns flowOf(listOf(book))
  }

  @After
  fun stop() {
    server.close()
    cache.fileFor(book)?.parentFile?.deleteRecursively()
  }

  @Test
  fun `nothing is cached before the cover is fetched`() {
    cache.fileFor(book).shouldBeNull()
  }

  @Test
  fun `a sibling image is cached under a name derived from its version`() = runTest {
    served = JPEG

    cache.fetch(source, book, WebDavCredentials("casa", "pw"))

    val file = cache.fileFor(book)
    file.shouldNotBe(null)
    file!!.readBytes() shouldBe JPEG
    file.name.endsWith(".jpg") shouldBe true
    // and it is not fetched twice
    cache.fetch(source, book, WebDavCredentials("casa", "pw"))
    requests.size shouldBe 1
  }

  @Test
  fun `a new version on the server is a new file, and the old one is pruned`() = runTest {
    served = JPEG
    cache.fetch(source, book, null)
    val old = cache.fileFor(book)!!

    val replaced = book.copy(coverVersion = "2000-1800000000000")
    cache.fetch(source, replaced, null)
    cache.prune("src1", listOf(replaced))

    val fresh = cache.fileFor(replaced)!!
    fresh.name shouldNotBe old.name
    old.exists() shouldBe false
  }

  @Test
  fun `art carried inside the audio is read with byte ranges instead of a download`() = runTest {
    served = m4b(artwork = JPEG)
    // the server folder has the audio alone: the cover can only come out of the container
    val inContainer = book.copy(
      coverPath = null,
      coverVersion = null,
      files = listOf(RemoteFile("El túnel.m4b", served.size.toLong(), 1_700_000_000_000)),
    )

    cache.fetch(source, inContainer, null)

    cache.fileFor(inContainer)!!.readBytes() shouldBe JPEG
    requests.map { it.headers["Range"] }.shouldContain("bytes=0-7")
    // the sample tables of a real book are tens of megabytes; only the metadata was asked for
    requests.none { it.headers["Range"] == "bytes=0-" + (served.size - 1) } shouldBe true
  }

  @Test
  fun `art carried inside an mp3 id3v2 apic tag is read with byte ranges instead of a download`() = runTest {
    served = javaClass.classLoader!!.getResourceAsStream("sample_with_cover.mp3")!!.use { it.readBytes() }
    val mp3Book = book.copy(
      coverPath = null,
      coverVersion = null,
      files = listOf(RemoteFile("01.mp3", served.size.toLong(), 1_700_000_000_000)),
    )

    cache.fetch(source, mp3Book, null)

    val cached = cache.fileFor(mp3Book)
    cached.shouldNotBe(null)
    cached!!.name.endsWith(".jpg") shouldBe true
    cached.readBytes().take(2) shouldBe listOf(0xFF.toByte(), 0xD8.toByte())
    requests.map { it.headers["Range"] }.shouldContain("bytes=0-9")
    requests.none { it.headers["Range"] == "bytes=0-" + (served.size - 1) } shouldBe true
  }

  @Test
  fun `replacing an mp3 with embedded cover creates a new cached version and prunes the old one`() = runTest {
    served = javaClass.classLoader!!.getResourceAsStream("sample_with_cover.mp3")!!.use { it.readBytes() }
    val first = book.copy(
      coverPath = null,
      coverVersion = null,
      files = listOf(RemoteFile("01.mp3", served.size.toLong(), 1_700_000_000_000)),
    )
    cache.fetch(source, first, null)
    val old = cache.fileFor(first)!!

    val updated = first.copy(
      files = listOf(RemoteFile("01.mp3", served.size.toLong(), 1_800_000_000_000)),
    )
    cache.fetch(source, updated, null)
    cache.prune("src1", listOf(updated))

    val fresh = cache.fileFor(updated)!!
    fresh.name shouldNotBe old.name
    old.exists() shouldBe false
  }

  @Test
  fun `a book without a sibling image and without embedded art has no cover`() = runTest {
    served = m4b(artwork = null)
    val inContainer = book.copy(
      coverPath = null,
      coverVersion = null,
      files = listOf(RemoteFile("El túnel.m4b", served.size.toLong(), null)),
    )

    cache.fetch(source, inContainer, null)

    cache.fileFor(inContainer).shouldBeNull()
  }

  @Test
  fun `a server that hides the artwork leaves the library on the default figure`() = runTest {
    served = JPEG
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse = MockResponse.Builder().code(404).build()
    }

    cache.fetch(source, book, null)

    cache.fileFor(book).shouldBeNull()
  }

  @Test
  fun `ensureAll fills what the system evicted from the app cache`() = runTest {
    served = JPEG

    cache.ensureAll()

    cache.fileFor(book)?.readBytes() shouldBe JPEG
  }

  @Test
  fun `two callers asking for the same cover at once fetch it once`() = runTest {
    served = JPEG
    server.dispatcher = slowJpegDispatcher()

    val first = async(Dispatchers.IO) { cache.fetchIfMissing(source, book, null) }
    awaitCondition { requests.isNotEmpty() }
    val second = async(Dispatchers.IO) { cache.fetchIfMissing(source, book, null) }
    withContext(Dispatchers.IO) { Thread.sleep(150) }
    requests.size shouldBe 1

    first.await() shouldBe true
    second.await() shouldBe false
    requests.size shouldBe 1
  }

  @Test
  fun `concurrent ensureAll calls share a single fetch`() = runTest {
    served = JPEG
    server.dispatcher = slowJpegDispatcher()

    val first = async(Dispatchers.IO) { cache.ensureAll() }
    awaitCondition { requests.isNotEmpty() }
    val second = async(Dispatchers.IO) { cache.ensureAll() }
    withContext(Dispatchers.IO) { Thread.sleep(150) }
    requests.size shouldBe 1

    first.await()
    second.await()
    requests.size shouldBe 1
    cache.fileFor(book)!!.readBytes() shouldBe JPEG
  }

  @Test
  fun `a book with no artwork is not fetched again for its version`() = runTest {
    served = m4b(artwork = null)
    val inContainer = book.copy(
      coverPath = null,
      coverVersion = null,
      files = listOf(RemoteFile("El túnel.m4b", served.size.toLong(), 1_700_000_000_000)),
    )
    coEvery { books.flow("src1") } returns flowOf(listOf(inContainer))

    cache.fetchIfMissing(source, inContainer, null) shouldBe false
    val requestsAfterFirst = requests.size
    (requestsAfterFirst > 0) shouldBe true
    cache.fetchIfMissing(source, inContainer, null) shouldBe false
    requests.size shouldBe requestsAfterFirst

    cache.ensureAll()
    requests.size shouldBe requestsAfterFirst

    val updated = inContainer.copy(
      files = listOf(RemoteFile("El túnel.m4b", served.size.toLong(), 1_700_000_000_001)),
    )
    coEvery { books.flow("src1") } returns flowOf(listOf(updated))
    cache.ensureAll()
    (requests.size > requestsAfterFirst) shouldBe true
  }

  private fun slowJpegDispatcher(): Dispatcher = object : Dispatcher() {
    override fun dispatch(request: RecordedRequest): MockResponse {
      requests += request
      return MockResponse.Builder()
        .code(200)
        .headersDelay(300, TimeUnit.MILLISECONDS)
        .body(Buffer().write(served))
        .build()
    }
  }

  private fun awaitCondition(
    timeoutMs: Long = 5_000,
    condition: () -> Boolean,
  ) {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    while (!condition()) {
      if (System.nanoTime() > deadline) throw AssertionError("Timed out waiting for the server")
      Thread.sleep(10)
    }
  }

  private companion object {
    val REQUIRE_RANGE = Regex("bytes=(\\d+)-(\\d*)")
    val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + "art".toByteArray()

    fun box(
      type: String,
      vararg children: ByteArray,
    ): ByteArray {
      val payload = children.reduceOrNull { a, b -> a + b } ?: ByteArray(0)
      return boxOf(type, payload)
    }

    fun boxOf(
      type: String,
      payload: ByteArray,
    ): ByteArray = int32(payload.size + 8) + type.toByteArray() + payload

    fun int32(value: Int): ByteArray =
      byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

    /** ftyp + a big mdat, so the metadata sits past a skip: the layout every real book has. */
    fun m4b(artwork: ByteArray?): ByteArray {
      val ftyp = boxOf("ftyp", "isom".toByteArray() + int32(512) + "isomiso2mp41".toByteArray())
      val mdat = boxOf("mdat", ByteArray(64 * 1024))
      val ilst = if (artwork == null) {
        box("ilst")
      } else {
        // a `data` box opens with the image type and a locale before the bytes themselves
        box("ilst", box("covr", boxOf("data", int32(13) + int32(0) + artwork)))
      }
      // `meta` is a full box: four bytes of version and flags before its children
      val meta = box("meta", int32(0) + box("hdlr", ByteArray(25)) + ilst)
      val moov = box("moov", box("mvhd", ByteArray(100)) + box("trak", ByteArray(2048)) + box("udta", meta))
      return ftyp + mdat + moov
    }
  }
}
