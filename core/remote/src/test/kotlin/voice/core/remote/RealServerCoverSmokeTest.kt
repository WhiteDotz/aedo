package voice.core.remote

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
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

/**
 * Manual smoke test against a real library: the artwork of a book that exists only on a server is read out of the
 * audio container over HTTP ranges. Skipped unless the environment points at a source, so CI never depends on one:
 *
 * ```
 * AEO_DAV_URL=http://192.168.1.250:5010/ AEO_DAV_USER=casa AEO_DAV_PASSWORD=… AEO_DAV_BOOK="Some folder" \
 *   ./gradlew :core:remote:testDebugUnitTest --tests '*RealServerCoverSmokeTest*'
 * ```
 */
@RunWith(AndroidJUnit4::class)
class RealServerCoverSmokeTest {

  private val baseUrl: String? = System.getenv("AEO_DAV_URL")
  private val user: String? = System.getenv("AEO_DAV_USER")
  private val password: String? = System.getenv("AEO_DAV_PASSWORD")
  private val bookName: String? = System.getenv("AEO_DAV_BOOK")
  private val audioName: String? = System.getenv("AEO_DAV_AUDIO")
  private val mp3BookName: String? = System.getenv("AEO_DAV_MP3_BOOK")
  private val mp3AudioName: String? = System.getenv("AEO_DAV_MP3_AUDIO")

  private val sources = mockk<RemoteSourceRepo>()
  private val books = mockk<RemoteBookRepo>()

  @Before
  fun skipWithoutServer() {
    assumeTrue(baseUrl != null && user != null && password != null)
  }

  @Test
  fun `the cover of a server book comes out of its audio over ranges`() = runTest {
    assumeTrue(bookName != null && audioName != null)
    assertCoverExtractedFromAudio(bookName!!, audioName!!)
  }

  @Test
  fun `the cover of a server mp3 comes out of its id3v2 apic tag over ranges`() = runTest {
    assumeTrue(mp3BookName != null && mp3AudioName != null)
    assertCoverExtractedFromAudio(mp3BookName!!, mp3AudioName!!)
  }

  private suspend fun assertCoverExtractedFromAudio(
    folder: String,
    audio: String,
  ) {
    val source = RemoteSource(
      id = "real",
      label = "real",
      baseUrl = baseUrl!!,
      username = user,
      addedAt = Instant.EPOCH,
    )
    val book = RemoteBook(
      sourceId = source.id,
      relativePath = folder,
      displayName = folder,
      files = listOf(RemoteFile(audio, 0, null)),
      coverPath = null,
      seenAt = Instant.EPOCH,
    )
    coEvery { sources.all() } returns listOf(source)
    coEvery { books.flow(source.id) } returns flowOf(listOf(book))
    val storedCredentials = mockk<RemoteCredentials>()
    coEvery { storedCredentials.get(source.id) } returns WebDavCredentials(user!!, password!!)
    val cache = RemoteCoverCache(
      WebDavClient(OkHttpClient()),
      sources,
      books,
      storedCredentials,
      ApplicationProvider.getApplicationContext(),
    )

    cache.ensureAll()

    val cover = cache.fileFor(book).shouldNotBeNull()
    // every image the app can show starts with a known signature; the decoder rejects anything else
    val signature = cover.readBytes().copyOf(8)
    (
      signature.take(2) == listOf(0xFF.toByte(), 0xD8.toByte()) ||
        signature.take(4) == listOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte())
      ) shouldBe true
    (cover.length() > 1_000L) shouldBe true
  }
}
