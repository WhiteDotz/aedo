package voice.core.remote.webdav

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import voice.core.remote.MultiStatusFixtures
import java.time.Instant

class MultiStatusParserTest {

  private fun fixture(name: String): String = checkNotNull(javaClass.classLoader?.getResource(name)).readText()

  @Test
  fun `decodes utf8 percent encoded names and marks collections`() {
    val entries = MultiStatusParser.parse(fixture("multistatus-hacdias.xml"), "http://h:5010/audiolibros/".toHttpUrl())

    entries.map { it.name } shouldContainExactly listOf("El túnel [B0DNNQXDDM]", "Settle Down [B0H61TDR8Q]")
    entries.all { it.isCollection } shouldBe true
    entries.first().url shouldBe "http://h:5010/audiolibros/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/".toHttpUrl()
  }

  @Test
  fun `skips the requested collection itself`() {
    val entries = MultiStatusParser.parse(
      fixture("multistatus-book.xml"),
      "http://h:5010/audiolibros/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/".toHttpUrl(),
    )

    entries.map { it.name } shouldContainExactly listOf("El túnel [B0DNNQXDDM].m4b")
  }

  @Test
  fun `reads getcontentlength and getlastmodified`() {
    val file = MultiStatusParser.parse(
      fixture("multistatus-book.xml"),
      "http://h:5010/audiolibros/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/".toHttpUrl(),
    ).single()

    file.isCollection shouldBe false
    file.sizeBytes shouldBe 240_045_484L
    file.modifiedAt shouldBe Instant.parse("2026-10-18T22:44:53Z")
  }

  @Test
  fun `tolerates a missing namespace prefix`() {
    val xml = """<?xml version="1.0"?><multistatus xmlns="DAV:">""" +
      """<response><href>/a/</href><propstat><prop><resourcetype><collection/></resourcetype></prop></propstat></response>""" +
      """<response><href>/a/b.mp3</href><propstat><prop><getcontentlength>5</getcontentlength></prop></propstat></response>""" +
      """</multistatus>"""

    val entries = MultiStatusParser.parse(xml, "http://h/a/".toHttpUrl())

    entries.single().name shouldBe "b.mp3"
    entries.single().sizeBytes shouldBe 5L
  }

  @Test
  fun `drops an entry whose decoded name contains a path separator`() {
    val xml = MultiStatusFixtures.multistatus(
      "/audiolibros/",
      listOf(
        MultiStatusFixtures.Entry("/audiolibros/..%2F..%2Fevil.m4b", collection = false, size = 1),
        MultiStatusFixtures.Entry("/audiolibros/good.m4b", collection = false, size = 1),
      ),
    )

    val entries = MultiStatusParser.parse(xml, "http://h:5010/audiolibros/".toHttpUrl())

    entries.map { it.name } shouldContainExactly listOf("good.m4b")
  }

  @Test
  fun `drops an entry that resolves outside the requested collection or on another host`() {
    val xml = MultiStatusFixtures.multistatus(
      "/audiolibros/",
      listOf(
        MultiStatusFixtures.Entry("/audiolibros/../evil.m4b", collection = false, size = 1),
        MultiStatusFixtures.Entry("/other/x.m4b", collection = false, size = 1),
        MultiStatusFixtures.Entry("http://evil.example/audiolibros/y.m4b", collection = false, size = 1),
        MultiStatusFixtures.Entry("/audiolibros/good.m4b", collection = false, size = 1),
      ),
    )

    val entries = MultiStatusParser.parse(xml, "http://h:5010/audiolibros/".toHttpUrl())

    entries.map { it.name } shouldContainExactly listOf("good.m4b")
  }
}
