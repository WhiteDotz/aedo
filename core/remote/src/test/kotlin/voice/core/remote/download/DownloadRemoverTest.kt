package voice.core.remote.download

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.folders.DownloadsRoot
import voice.core.data.remote.DownloadState
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteFile
import voice.core.data.repo.RemoteBookRepo
import voice.core.scanner.MediaScanTrigger
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class DownloadRemoverTest {

  private val root = DownloadsRoot(ApplicationProvider.getApplicationContext())
  private val books = mockk<RemoteBookRepo>(relaxUnitFun = true)
  private val scanTrigger = mockk<MediaScanTrigger>(relaxUnitFun = true)
  private val remover = DownloadRemover(root, books, scanTrigger)

  @Test
  fun `remove deletes the book folder, marks it NotDownloaded and rescans`() = runTest {
    val dir = File(root.sourceDir("src1"), "A").also { it.mkdirs() }
    File(dir, "01.mp3").writeText("x")
    coEvery { books.get("src1", "A") } returns
      RemoteBook(
        "src1",
        "A",
        "A",
        listOf(RemoteFile("01.mp3", 1, null)),
        coverPath = null,
        state = DownloadState.Downloaded,
        bookId = null,
        seenAt = Instant.EPOCH,
      )

    remover.remove("src1", "A")

    dir.exists().shouldBeFalse()
    coVerify { books.setState("src1", "A", DownloadState.NotDownloaded, null) }
    verify { scanTrigger.scan(restartIfScanning = true) }
  }

  @Test
  fun `remove of a single file book deletes just that file`() = runTest {
    val source = root.sourceDir("src1").also { it.mkdirs() }
    val file = File(source, "Suelto.mp3").also { it.writeText("x") }
    val other = File(source, "Otro.mp3").also { it.writeText("y") }
    coEvery { books.get("src1", "Suelto.mp3") } returns
      RemoteBook(
        "src1",
        "Suelto.mp3",
        "Suelto",
        listOf(RemoteFile("Suelto.mp3", 1, null)),
        coverPath = null,
        state = DownloadState.Downloaded,
        bookId = null,
        seenAt = Instant.EPOCH,
      )

    remover.remove("src1", "Suelto.mp3")

    file.exists().shouldBeFalse()
    other.exists().shouldBeTrue()
  }
}
