package voice.core.remote

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.data.BookId
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.webdav.WebDavCredentials
import voice.core.remote.webdav.WebDavException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

class RemoteLibraryRefresherTest {

  private val source = RemoteSource(id = "src1", label = "hp", baseUrl = "http://h:5010/", username = "casa", addedAt = Instant.EPOCH)
  private val sources = mockk<RemoteSourceRepo>()
  private val books = mockk<RemoteBookRepo>(relaxUnitFun = true)
  private val crawler = mockk<RemoteLibraryCrawler>()
  private val credentials = mockk<RemoteCredentials>()
  private val now = Instant.parse("2026-10-18T23:00:00Z")
  private val missingDir = File(System.getProperty("java.io.tmpdir"), "refresher-${UUID.randomUUID()}")
  private val downloadsRoot = mockk<DownloadsRoot> { every { sourceDir(any()) } returns missingDir }
  private val covers = mockk<RemoteCoverCache>(relaxUnitFun = true)
  private val refresher = RemoteLibraryRefresher(sources, books, crawler, credentials, downloadsRoot, covers)

  init {
    coEvery { sources.get("src1") } returns source
    coEvery { credentials.get("src1") } returns WebDavCredentials("casa", "pw")
    every { books.flow(any()) } returns flowOf(emptyList())
  }

  @Test
  fun `unauthorized keeps the known books untouched`() = runTest {
    coEvery { crawler.crawl(source, any()) } throws WebDavException(401, "PROPFIND")

    refresher.refresh("src1") shouldBe RefreshResult.Unauthorized

    coVerify(exactly = 0) { books.replaceAll(any(), any()) }
  }

  @Test
  fun `an io error is reported as unreachable and keeps the known books`() = runTest {
    coEvery { crawler.crawl(source, any()) } throws IOException("connect timed out")

    refresher.refresh("src1").shouldBeInstanceOf<RefreshResult.Unreachable>()

    coVerify(exactly = 0) { books.replaceAll(any(), any()) }
  }

  @Test
  fun `ok replaces the source's list with what was crawled`() = runTest {
    val crawled = listOf(
      RemoteBook(
        sourceId = "src1",
        relativePath = "El túnel [B0DNNQXDDM]",
        displayName = "El túnel",
        files = listOf(RemoteFile("El túnel [B0DNNQXDDM].m4b", 240_045_484, null)),
        coverPath = null,
        seenAt = now,
      ),
    )
    coEvery { crawler.crawl(source, WebDavCredentials("casa", "pw")) } returns crawled

    refresher.refresh("src1") shouldBe RefreshResult.Ok(books = 1)

    coVerify(exactly = 1) { books.replaceAll("src1", crawled) }
  }

  @Test
  fun `an unknown source id is unreachable`() = runTest {
    coEvery { sources.get("nope") } returns null

    refresher.refresh("nope").shouldBeInstanceOf<RefreshResult.Unreachable>()
  }

  @Test
  fun `a downloaded book whose files are gone is offered for download again`() = runTest {
    val book = RemoteBook(
      sourceId = "src1",
      relativePath = "El túnel [B0DNNQXDDM]",
      displayName = "El túnel",
      files = listOf(RemoteFile("El túnel [B0DNNQXDDM].m4b", 1, null)),
      coverPath = null,
      seenAt = now,
    )
    coEvery { crawler.crawl(source, any()) } returns listOf(book)
    every { books.flow("src1") } returns flowOf(listOf(book.copy(state = DownloadState.Downloaded, bookId = BookId("file:///gone"))))

    refresher.refresh("src1")

    coVerify { books.setState("src1", book.relativePath, DownloadState.NotDownloaded, null) }
  }

  @Test
  fun `refreshAll returns NoSources without crawling when none are configured`() = runTest {
    coEvery { sources.all() } returns emptyList()

    refresher.refreshAll() shouldBe RefreshAllResult.NoSources

    coVerify(exactly = 0) { crawler.crawl(any(), any()).let { } }
  }

  @Test
  fun `refreshAll refreshes every configured source and sums book counts`() = runTest {
    val second = source.copy(id = "src2", label = "nas")
    val bookA = RemoteBook(
      sourceId = "src1",
      relativePath = "A",
      displayName = "A",
      files = listOf(RemoteFile("A.m4b", 1, null)),
      coverPath = null,
      seenAt = now,
    )
    val bookB = bookA.copy(sourceId = "src2", relativePath = "B", displayName = "B")
    coEvery { sources.all() } returns listOf(source, second)
    coEvery { sources.get("src2") } returns second
    coEvery { credentials.get("src2") } returns WebDavCredentials("casa", "pw")
    coEvery { crawler.crawl(source, any()) } returns listOf(bookA)
    coEvery { crawler.crawl(second, any()) } returns listOf(bookB, bookB.copy(relativePath = "C", displayName = "C"))

    refresher.refreshAll() shouldBe RefreshAllResult.Ok(books = 3)
  }

  @Test
  fun `refreshAll reports error when any source fails`() = runTest {
    coEvery { sources.all() } returns listOf(source)
    coEvery { crawler.crawl(source, any()) } throws WebDavException(401, "PROPFIND")

    refresher.refreshAll() shouldBe RefreshAllResult.Error(RefreshResult.Unauthorized)
  }
}
