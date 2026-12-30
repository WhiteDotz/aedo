package voice.core.remote.url

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipExtractorTest {

  @get:Rule
  val folder = TemporaryFolder()

  private fun zip(entries: Map<String, String>): File {
    val file = folder.newFile("pack.zip")
    ZipOutputStream(file.outputStream()).use { out ->
      entries.forEach { (name, content) ->
        out.putNextEntry(ZipEntry(name))
        out.write(content.toByteArray())
        out.closeEntry()
      }
    }
    return file
  }

  @Test
  fun `extracts only audio and images, flat, and skips traversal and hidden entries`() {
    val zip = zip(
      mapOf(
        "01.mp3" to "one",
        "sub/02.mp3" to "two",
        "../evil.mp3" to "evil",
        "notas.txt" to "txt",
        ".DS_Store" to "ds",
        "sub/" to "",
        "cover.jpg" to "img",
      ),
    )
    val into = folder.newFolder("book")

    val written = ZipExtractor.extractAudio(zip, into)

    written.map { it.name }.sorted() shouldContainExactly listOf("01.mp3", "02.mp3", "cover.jpg")
    File(into, "02.mp3").readText() shouldBe "two"
    File(into, "evil.mp3").exists() shouldBe false
    File(into.parentFile, "evil.mp3").exists() shouldBe false
    File(into, "notas.txt").exists() shouldBe false
  }

  @Test
  fun `files with the same name in different folders keep their folder as a prefix`() {
    val zip = zip(mapOf("disc1/01.mp3" to "one", "disc2/01.mp3" to "two", "disc2/02.mp3" to "three"))
    val into = folder.newFolder("book")

    val written = ZipExtractor.extractAudio(zip, into)

    written.map { it.name }.sorted() shouldContainExactly listOf("02.mp3", "disc1 - 01.mp3", "disc2 - 01.mp3")
    File(into, "disc1 - 01.mp3").readText() shouldBe "one"
    File(into, "disc2 - 01.mp3").readText() shouldBe "two"
  }

  @Test
  fun `too many entries are rejected and nothing is left behind`() {
    val zip = zip(mapOf("01.mp3" to "one", "02.mp3" to "two", "03.mp3" to "three"))
    val into = folder.newFolder("too-many")

    shouldThrow<ZipLimitException> { ZipExtractor.extractAudio(zip, into, maxEntries = 2) }

    File(into, "01.mp3").exists() shouldBe false
    File(into, "02.mp3").exists() shouldBe false
    File(into, "03.mp3").exists() shouldBe false
  }

  @Test
  fun `contents over the total size limit are rejected and cleaned up`() {
    val zip = zip(mapOf("01.mp3" to "12345", "02.mp3" to "67890"))
    val into = folder.newFolder("too-big")

    shouldThrow<ZipLimitException> { ZipExtractor.extractAudio(zip, into, maxTotalBytes = 8) }

    into.listFiles().orEmpty().toList() shouldBe emptyList()
  }

  @Test
  fun `a suspicious compression ratio is rejected`() {
    val zip = zip(mapOf("bomb.mp3" to "x".repeat(100_000)))
    val into = folder.newFolder("bomb")

    shouldThrow<ZipLimitException> { ZipExtractor.extractAudio(zip, into, maxCompressionRatio = 2.0) }

    into.listFiles().orEmpty().toList() shouldBe emptyList()
  }
}
