package voice.core.documentfile

import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RealCachedDocumentFileFactoryTest {

  @get:Rule
  val folder = TemporaryFolder()

  @Test
  fun `a file uri is backed by the file system, not by the document provider`() {
    val library = folder.newFolder("library")
    File(library, "src1/Libro").mkdirs()
    File(library, "src1/Libro/01.mp3").writeText("x")
    File(library, ".sync").mkdirs()

    val document = RealCachedDocumentFileFactory(ApplicationProvider.getApplicationContext()).create(library.toUri())

    document.shouldBeInstanceOf<FileBasedDocumentFile>()
    document.children.map { it.name } shouldContainExactly listOf("src1")
    document.children.single().children.single().children.map { it.name } shouldContainExactly listOf("01.mp3")
  }
}
