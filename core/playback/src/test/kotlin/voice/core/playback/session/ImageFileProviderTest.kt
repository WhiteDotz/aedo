package voice.core.playback.session

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ImageFileProviderTest {

  private val application: Application = ApplicationProvider.getApplicationContext()

  @Test
  fun `only files under bookCovers can be shared`() {
    val covers = File(application.filesDir, "bookCovers").apply { mkdirs() }
    val cover = File(covers, "dune.png")
    cover.writeText("img")

    resolveShareableCover(application, cover) shouldBe cover.canonicalFile
  }

  @Test
  fun `datastore diagnostic log and traversal attempts are rejected`() {
    val diagnostic = File(application.filesDir, "diagnostic.log").apply { writeText("log") }
    val datastore = File(application.filesDir, "datastore/remoteCredentials.enc").apply {
      parentFile?.mkdirs()
      writeText("secret")
    }
    val traversal = File(application.filesDir, "bookCovers/../diagnostic.log")

    shouldThrow<IllegalArgumentException> { resolveShareableCover(application, diagnostic) }
    shouldThrow<IllegalArgumentException> { resolveShareableCover(application, datastore) }
    shouldThrow<IllegalArgumentException> { resolveShareableCover(application, traversal) }
  }
}
