package voice.core.data.store.snapshot

import io.kotest.matchers.shouldBe
import org.junit.Test

class LegacyBackupBundleLimitTest {

  @Test
  fun `legacy json bundle over the cap is rejected`() {
    "123456".byteInputStream().readUtf8LimitedOrNull(5) shouldBe null
  }

  @Test
  fun `legacy json bundle within the cap is read`() {
    "12345".byteInputStream().readUtf8LimitedOrNull(5) shouldBe "12345"
  }
}
