package voice.core.logging.diagnostic

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.io.path.createTempDirectory

class DiagnosticLogTest {

  private lateinit var tempDir: File
  private lateinit var logFile: File
  private val clock: Clock = Clock.fixed(Instant.parse("2026-11-09T20:15:32.123Z"), ZoneId.of("UTC"))

  @Before
  fun setUp() {
    tempDir = createTempDirectory("diagnostic-log-test").toFile()
    logFile = File(tempDir, DiagnosticLog.FILE_NAME)
  }

  @After
  fun tearDown() {
    tempDir.deleteRecursively()
  }

  private fun createLog() = DiagnosticLog(
    file = logFile,
    versionName = { "1.2.3" },
    clock = clock,
  )

  @Test
  fun `entries carry local timestamp, version and severity`() {
    val log = createLog()
    log.log("ERROR", "Algo falló")

    val expected = "2026-11-09 20:15:32.123 | v1.2.3 | ERROR | Algo falló"
    assertEquals(listOf(expected), log.entries())
  }

  @Test
  fun `multiline messages stay inside a single entry`() {
    val log = createLog()
    log.log("ERROR", "Excepción no capturada:\njava.lang.IllegalStateException: boom\n  at Foo.bar(Foo.kt:1)")

    val entries = log.entries()
    assertEquals(1, entries.size)
    assertTrue(entries[0].startsWith("2026-11-09 20:15:32.123 | v1.2.3 | ERROR | Excepción no capturada:"))
    assertTrue(entries[0].endsWith("(Foo.kt:1)"))
  }

  @Test
  fun `clear removes everything`() {
    val log = createLog()
    log.event("Aplicación iniciada")
    log.clear()

    assertTrue(log.entries().isEmpty())
    assertEquals("", log.content())
  }

  @Test
  fun `flush persists queued entries in the order they were logged`() {
    val log = createLog()
    repeat(100) { index ->
      log.event("Evento $index")
    }

    log.flush()

    val lines = logFile.readLines()
    assertEquals(100, lines.size)
    assertEquals(
      (0 until 100).map { "Evento $it" },
      lines.map { line -> line.substringAfter(" | EVENTO | ") },
    )
  }

  @Test
  fun `clear discards entries still waiting for the writer`() {
    val log = createLog()
    repeat(20) { index ->
      log.event("Evento $index")
    }

    log.clear()
    log.flush()

    assertTrue(log.entries().isEmpty())
    assertTrue(!logFile.exists())
  }

  @Test
  fun `rotation drops the head and keeps whole recent entries`() {
    val log = createLog()
    repeat(4_000) { index ->
      log.event("Evento número $index con texto de relleno para superar el límite rápido")
      if (index % 256 == 255) log.flush()
    }
    log.flush()

    val size = logFile.length()
    assertTrue("log should stay bounded, was $size bytes", size <= 300L * 1024 + 1_000)
    val entries = log.entries()
    assertTrue("rotation should drop old entries", !entries.first().contains("Evento número 0 "))
    assertTrue("the newest entry must survive", entries.last().contains("Evento número 3999"))
    assertTrue("every entry must keep its header", entries.all { it.matches(ENTRY_REGEX) })
  }

  private companion object {
    val ENTRY_REGEX = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} \| v1\.2\.3 \| (EVENTO|INFO|AVISO|ERROR) \| .*""")
  }
}
