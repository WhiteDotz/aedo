package voice.core.data.folders

import android.content.Context
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DownloadsRootTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val root = DownloadsRoot(context)

  @Test
  fun `the root is the library folder inside the app's external files dir`() {
    root.dir shouldBe File(context.getExternalFilesDirs(null)[0], "library")
  }

  @Test
  fun `sources and direct urls get their own sub folders`() {
    root.sourceDir("src1") shouldBe File(root.dir, "src1")
    root.urlsDir() shouldBe File(root.dir, "urls")
  }

  @Test
  fun `ensureExists creates the folder`() {
    root.dir.deleteRecursively()
    root.ensureExists().isDirectory.shouldBeTrue()
  }

  @Test
  fun `the initializer registers the root as a Downloads folder on app start`() {
    val folders = mockk<AudiobookFolders>(relaxed = true)

    DownloadsFolderInitializer(root, folders).onAppStart(mockk(relaxed = true))

    root.dir.isDirectory.shouldBeTrue()
    verify(exactly = 1) { folders.add(root.dir.toUri(), FolderType.Downloads) }
  }
}
