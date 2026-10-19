package voice.core.remote.url

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.folders.DownloadsRoot
import voice.core.remote.download.FileDownloader
import voice.core.remote.webdav.WebDavClient
import voice.core.scanner.MediaScanTrigger
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DirectUrlImporterTest {

  private val server = MockWebServer()
  private val root = DownloadsRoot(ApplicationProvider.getApplicationContext())
  private val scanTrigger = mockk<MediaScanTrigger>(relaxUnitFun = true)
  private val client = WebDavClient(OkHttpClient())
  private val importer = DirectUrlImporter(client, FileDownloader(client), root, scanTrigger)

  @Before
  fun start() = server.start()

  @After
  fun stop() {
    server.close()
    root.dir.deleteRecursively()
  }

  @Test
  fun `an m4b url lands in the urls dir under its own folder and triggers a scan`() = runTest {
    repeat(2) {
      server.enqueue(
        MockResponse.Builder().code(
          200,
        ).addHeader("Content-Disposition", "attachment; filename*=UTF-8''Libro%20uno.m4b").body("audio").build(),
      )
    }

    val dir = importer.import(server.url("/d/file"))

    dir shouldBe File(root.urlsDir(), "Libro uno")
    File(dir, "Libro uno.m4b").readText() shouldBe "audio"
    verify { scanTrigger.scan(restartIfScanning = true) }
  }

  @Test
  fun `a zip is extracted into the folder and removed`() = runTest {
    val bytes = ByteArrayOutputStream().also { out ->
      ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry("01.mp3"))
        zip.write("one".toByteArray())
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("readme.txt"))
        zip.write("x".toByteArray())
        zip.closeEntry()
      }
    }.toByteArray()
    repeat(2) { server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()) }

    val dir = importer.import(server.url("/d/pack.zip"))

    dir shouldBe File(root.urlsDir(), "pack")
    File(dir, "01.mp3").readText() shouldBe "one"
    File(dir, "pack.zip").exists().shouldBeFalse()
    File(dir, "readme.txt").exists().shouldBeFalse()
  }
}
