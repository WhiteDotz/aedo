package voice.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class FileFingerprintTest {

  private val saf = chapter(
    "content://com.android.externalstorage.documents/tree/primary%3ALibros/document/" +
      "primary%3ALibros%2FEl%20t%C3%BAnel%20%5BB0DNNQXDDM%5D%2FEl%20t%C3%BAnel%20%5BB0DNNQXDDM%5D.m4b",
    size = 240_123_456,
  )
  private val file = chapter(
    "file:///storage/emulated/0/Android/data/mx.whitedot.audiolibros/files/library/src1/" +
      "El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D.m4b",
    size = 240_123_456,
  )

  @Test
  fun `same names and sizes give the same key on file and saf uris`() {
    listOf(saf).syncKey() shouldBe listOf(file).syncKey()
  }

  @Test
  fun `a different size gives a different key`() {
    listOf(file).syncKey() shouldNotBe listOf(file.copy(fileSize = 1)).syncKey()
  }

  @Test
  fun `a zero size yields no key`() {
    listOf(chapter("file:///a/b.m4b", size = 0)).syncKey() shouldBe null
  }

  @Test
  fun `order matters`() {
    val a = chapter("file:///a/01.mp3", size = 10)
    val b = chapter("file:///a/02.mp3", size = 20)
    listOf(a, b).syncKey() shouldNotBe listOf(b, a).syncKey()
  }

  @Test
  fun `fingerprints decode the file name`() {
    listOf(file).fingerprints() shouldBe listOf(FileFingerprint(name = "El túnel [B0DNNQXDDM].m4b", size = 240_123_456))
  }

  private fun chapter(
    uri: String,
    size: Long,
  ): Chapter = Chapter(
    id = ChapterId(uri),
    name = null,
    duration = 1_000,
    fileLastModified = Instant.EPOCH,
    markData = emptyList(),
    fileSize = size,
  )
}
