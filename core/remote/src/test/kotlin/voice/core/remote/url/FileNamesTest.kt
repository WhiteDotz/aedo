package voice.core.remote.url

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class FileNamesTest {

  @Test
  fun `prefers the rfc5987 filename star`() {
    FileNames.fromResponse(
      "http://x/a/b.bin".toHttpUrl(),
      "attachment; filename=\"other.mp3\"; filename*=UTF-8''El%20t%C3%BAnel.m4b",
    ) shouldBe
      "El túnel.m4b"
  }

  @Test
  fun `falls back to the plain filename then to the last path segment`() {
    FileNames.fromResponse("http://x/a/b.bin".toHttpUrl(), "attachment; filename=\"Libro.mp3\"") shouldBe "Libro.mp3"
    FileNames.fromResponse("http://x/a/Libro%20dos.m4b".toHttpUrl(), null) shouldBe "Libro dos.m4b"
    FileNames.fromResponse("http://x/a/pack.zip?token=1".toHttpUrl(), null) shouldBe "pack.zip"
  }

  @Test
  fun `rejects unknown extensions and path tricks`() {
    shouldThrow<UnsupportedFileException> { FileNames.fromResponse("http://x/a/x.exe".toHttpUrl(), null) }
    shouldThrow<UnsupportedFileException> { FileNames.fromResponse("http://x/a/".toHttpUrl(), null) }
    FileNames.fromResponse("http://x/a/b.bin".toHttpUrl(), "attachment; filename=\"../../evil.mp3\"") shouldBe "evil.mp3"
  }
}
