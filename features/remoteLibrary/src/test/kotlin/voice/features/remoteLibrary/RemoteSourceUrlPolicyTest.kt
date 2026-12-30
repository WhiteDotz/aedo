package voice.features.remoteLibrary

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.Test
import voice.features.remoteLibrary.addSource.RemoteSourceUrlPolicy
import voice.features.remoteLibrary.addSource.RemoteUrlError
import voice.features.remoteLibrary.addSource.RemoteUrlResult

class RemoteSourceUrlPolicyTest {

  @Test
  fun `https is allowed to any public host`() {
    val result = RemoteSourceUrlPolicy.normalize("https://books.example.com/dav")

    val valid = result.shouldBeInstanceOf<RemoteUrlResult.Valid>()
    valid.base.toString() shouldBe "https://books.example.com/dav"
  }

  @Test
  fun `plain http is rejected for a public host`() {
    val result = RemoteSourceUrlPolicy.normalize("http://books.example.com/dav")

    val invalid = result.shouldBeInstanceOf<RemoteUrlResult.Invalid>()
    invalid.error shouldBe RemoteUrlError.InsecureHttp
  }

  @Test
  fun `plain http allows private IPv4 CGNAT tailnet and loopback addresses`() {
    for (address in listOf(
      "192.168.1.250",
      "10.0.0.5",
      "172.16.0.1",
      "172.31.255.254",
      "100.123.45.30",
      "100.64.0.1",
      "100.127.255.254",
      "127.0.0.1",
      "169.254.1.1",
      "localhost",
      "mi-servidor",
      "nas.local",
    )) {
      val result = RemoteSourceUrlPolicy.normalize("http://$address:5010/audiolibros/")
      result.shouldBeInstanceOf<RemoteUrlResult.Valid>()
    }
  }

  @Test
  fun `plain http rejects public and out-of-range IPv4 addresses`() {
    for (address in listOf(
      "8.8.8.8",
      "172.32.0.1",
      "172.15.255.255",
      "100.63.255.255",
      "100.128.0.1",
      "192.169.0.1",
      "1.1.1.1",
    )) {
      val result = RemoteSourceUrlPolicy.normalize("http://$address/audiolibros/")
      val invalid = result.shouldBeInstanceOf<RemoteUrlResult.Invalid>()
      invalid.error shouldBe RemoteUrlError.InsecureHttp
    }
  }

  @Test
  fun `plain http allows private and link-local IPv6 literals`() {
    for (address in listOf(
      "[::1]",
      "[fd7a:115c:a1e0::1]",
      "[fe80::1]",
      "[::ffff:192.168.1.5]",
    )) {
      val result = RemoteSourceUrlPolicy.normalize("http://$address:5010/audiolibros/")
      result.shouldBeInstanceOf<RemoteUrlResult.Valid>()
    }
  }

  @Test
  fun `plain http rejects a public IPv6 literal`() {
    val result = RemoteSourceUrlPolicy.normalize("http://[2001:db8::1]/audiolibros/")

    val invalid = result.shouldBeInstanceOf<RemoteUrlResult.Invalid>()
    invalid.error shouldBe RemoteUrlError.InsecureHttp
    RemoteSourceUrlPolicy.normalize("https://[2001:db8::1]/audiolibros/")
      .shouldBeInstanceOf<RemoteUrlResult.Valid>()
  }

  @Test
  fun `scheme-less private host keeps the house server experience over http`() {
    val tailnet = RemoteSourceUrlPolicy.normalize("100.123.45.30:5010/audiolibros/")
    tailnet.shouldBeInstanceOf<RemoteUrlResult.Valid>().base.scheme shouldBe "http"

    val lan = RemoteSourceUrlPolicy.normalize("192.168.1.250:5010")
    lan.shouldBeInstanceOf<RemoteUrlResult.Valid>().base.toString() shouldBe "http://192.168.1.250:5010/"

    val local = RemoteSourceUrlPolicy.normalize("localhost:5010")
    local.shouldBeInstanceOf<RemoteUrlResult.Valid>().base.scheme shouldBe "http"

    val hostname = RemoteSourceUrlPolicy.normalize("mi-servidor:5010")
    hostname.shouldBeInstanceOf<RemoteUrlResult.Valid>().base.scheme shouldBe "http"
  }

  @Test
  fun `scheme-less public host defaults to https`() {
    val result = RemoteSourceUrlPolicy.normalize("books.example.com/dav")

    val valid = result.shouldBeInstanceOf<RemoteUrlResult.Valid>()
    valid.base.scheme shouldBe "https"
    valid.base.toString() shouldBe "https://books.example.com/dav"
  }

  @Test
  fun `URLs with embedded credentials are rejected`() {
    for (input in listOf(
      "https://user:pass@books.example.com/dav",
      "http://user:pass@192.168.1.250:5010/",
      "https://user@books.example.com/",
      "user:pass@192.168.1.250:5010",
    )) {
      val result = RemoteSourceUrlPolicy.normalize(input)
      val invalid = result.shouldBeInstanceOf<RemoteUrlResult.Invalid>()
      invalid.error shouldBe RemoteUrlError.CredentialsInUrl
    }
  }

  @Test
  fun `query and fragment are stripped from the stored address`() {
    val result = RemoteSourceUrlPolicy.normalize("https://books.example.com/dav?token=abc#section")

    val valid = result.shouldBeInstanceOf<RemoteUrlResult.Valid>()
    valid.base.toString() shouldBe "https://books.example.com/dav"
  }

  @Test
  fun `empty unsupported or malformed addresses are invalid`() {
    for (input in listOf("", "   ", "ftp://192.168.1.250/", "http://:5010/", "http://[not-ipv6]/", "not a url")) {
      val result = RemoteSourceUrlPolicy.normalize(input)
      val invalid = result.shouldBeInstanceOf<RemoteUrlResult.Invalid>()
      invalid.error shouldBe RemoteUrlError.Invalid
    }
  }
}
