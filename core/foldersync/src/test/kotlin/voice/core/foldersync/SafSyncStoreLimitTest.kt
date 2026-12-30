package voice.core.foldersync

import io.kotest.matchers.shouldBe
import org.junit.Test

class SafSyncStoreLimitTest {

  @Test
  fun `sync sidecar at or under the limit is decoded`() {
    readSyncFileText("12345".byteInputStream(), maxBytes = 5) shouldBe "12345"
  }

  @Test
  fun `sync sidecar over the limit is rejected instead of read unbounded`() {
    readSyncFileText("123456".byteInputStream(), maxBytes = 5) shouldBe null
  }
}
