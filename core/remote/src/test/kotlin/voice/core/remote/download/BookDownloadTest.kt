package voice.core.remote.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.RemoteBookRepo
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.RemoteCredentials
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException

@RunWith(AndroidJUnit4::class)
class BookDownloadTest {

  @get:Rule
  val folder = TemporaryFolder()

  private val book = RemoteBook(
    sourceId = "src1",
    relativePath = "a.m4b",
    displayName = "a",
    files = listOf(RemoteFile("a.m4b", 3, null)),
    coverPath = null,
    seenAt = Instant.EPOCH,
  )
  private val source = RemoteSource(id = "src1", label = "hp", baseUrl = "http://h:5010/", username = "casa", addedAt = Instant.EPOCH)
  private val bookRepo = mockk<RemoteBookRepo>(relaxUnitFun = true).also { coEvery { it.get("src1", "a.m4b") } returns book }
  private val sourceRepo = mockk<RemoteSourceRepo>().also { coEvery { it.get("src1") } returns source }
  private val credentials = mockk<RemoteCredentials>().also { coEvery { it.get("src1") } returns null }
  private val root = mockk<DownloadsRoot>().also { every { it.sourceDir("src1") } answers { folder.root } }
  private val downloader = mockk<FileDownloader>()
  private val notifications = mockk<DownloadNotifications>().also { every { it.foregroundInfo(any(), any(), any()) } returns mockk() }
  private val graph = mockk<BookDownloadWorker.Graph>().also {
    every { it.remoteBookRepo } returns bookRepo
    every { it.remoteSourceRepo } returns sourceRepo
    every { it.remoteCredentials } returns credentials
    every { it.downloadsRoot } returns root
    every { it.fileDownloader } returns downloader
    every { it.mediaScanTrigger } returns mockk<MediaScanTrigger>(relaxUnitFun = true)
    every { it.downloadNotifications } returns notifications
  }

  private fun hooks(foreground: suspend (ForegroundInfo) -> Unit = {}) = object : BookDownload.Hooks {
    override suspend fun foreground(info: ForegroundInfo) = foreground(info)

    override fun progress(data: Data) = Unit
  }

  @Test
  fun `a foreground service that cannot start does not stop the download`() = runTest {
    coEvery { downloader.download(any(), any(), any(), any(), any(), any()) } returns Unit

    val result = BookDownload(graph).run(
      workId = UUID.randomUUID(),
      sourceId = "src1",
      relativePath = "a.m4b",
      attempt = 0,
      hooks = hooks { throw IllegalStateException("ForegroundServiceStartNotAllowedException") },
    )

    result shouldBe ListenableWorker.Result.success()
    coVerify { bookRepo.setState("src1", "a.m4b", DownloadState.Downloaded, any()) }
  }

  @Test
  fun `an unexpected error marks the book failed instead of leaving it downloading`() = runTest {
    coEvery { downloader.download(any(), any(), any(), any(), any(), any()) } throws IllegalStateException("boom")

    val result = BookDownload(graph).run(UUID.randomUUID(), "src1", "a.m4b", attempt = 0, hooks = hooks())

    result shouldBe ListenableWorker.Result.failure()
    coVerify { bookRepo.setState("src1", "a.m4b", DownloadState.Failed, null) }
  }

  @Test
  fun `transient io failures retry until attempts are exhausted then mark failed`() = runTest {
    coEvery { downloader.download(any(), any(), any(), any(), any(), any()) } throws IOException("timeout")
    val download = BookDownload(graph)

    for (attempt in 0..1) {
      download.run(UUID.randomUUID(), "src1", "a.m4b", attempt = attempt, hooks = hooks()) shouldBe
        ListenableWorker.Result.retry()
      coVerify(exactly = 0) { bookRepo.setState("src1", "a.m4b", DownloadState.Failed, null) }
    }

    download.run(UUID.randomUUID(), "src1", "a.m4b", attempt = 2, hooks = hooks()) shouldBe
      ListenableWorker.Result.failure()

    coVerify(exactly = 3) { bookRepo.setState("src1", "a.m4b", DownloadState.Downloading, null) }
    coVerify(exactly = 1) { bookRepo.setState("src1", "a.m4b", DownloadState.Failed, null) }
    coVerify(exactly = 0) { bookRepo.setState("src1", "a.m4b", DownloadState.Downloaded, any()) }
  }

  @Test
  fun `cancellation leaves the book downloading and is rethrown`() = runTest {
    coEvery { downloader.download(any(), any(), any(), any(), any(), any()) } throws CancellationException("stopped")

    val error = shouldThrow<CancellationException> {
      BookDownload(graph).run(UUID.randomUUID(), "src1", "a.m4b", attempt = 0, hooks = hooks())
    }

    error.message shouldBe "stopped"
    coVerify(exactly = 1) { bookRepo.setState("src1", "a.m4b", DownloadState.Downloading, null) }
    coVerify(exactly = 0) { bookRepo.setState("src1", "a.m4b", DownloadState.Failed, null) }
    coVerify(exactly = 0) { bookRepo.setState("src1", "a.m4b", DownloadState.Downloaded, any()) }
  }

  @Test
  fun `a failure on the second of two files retries without marking the book downloaded`() = runTest {
    val multiFileBook = book.copy(
      relativePath = "book",
      displayName = "book",
      files = listOf(
        RemoteFile("a.m4b", 3, null),
        RemoteFile("b.m4b", 4, null),
      ),
    )
    coEvery { bookRepo.get("src1", "book") } returns multiFileBook
    val attemptedTargets = mutableListOf<String>()
    coEvery { downloader.download(any(), any(), any(), any(), any(), any()) } answers {
      val target = thirdArg<File>()
      attemptedTargets += target.name
      if (target.name == "b.m4b") throw IOException("second file failed")
    }

    val result = BookDownload(graph).run(
      workId = UUID.randomUUID(),
      sourceId = "src1",
      relativePath = "book",
      attempt = 0,
      hooks = hooks(),
    )

    result shouldBe ListenableWorker.Result.retry()
    attemptedTargets shouldBe listOf("a.m4b", "b.m4b")
    coVerify(exactly = 0) { bookRepo.setState("src1", "book", DownloadState.Downloaded, any()) }
    coVerify(exactly = 0) { bookRepo.setState("src1", "book", DownloadState.Failed, null) }
  }
}
