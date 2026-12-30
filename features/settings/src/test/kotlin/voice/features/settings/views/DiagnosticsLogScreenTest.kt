package voice.features.settings.views

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsLogScreenTest {

  @Test
  fun `events keeps EVENTO and INFO entries`() {
    val entries = listOf(
      "2026-11-09 20:15:32.123 | v1.2.3 | EVENTO | Aplicación iniciada · Android 16 (API 36)",
      "2026-11-09 20:16:01.456 | v1.2.3 | INFO | Pantalla: BookOverview",
      "2026-11-09 20:16:02.000 | v1.2.3 | ERROR | Algo falló",
    )

    val visible = filterEntriesByLevel(entries, LevelFilter.EVENTS)

    assertEquals(
      listOf(
        "2026-11-09 20:15:32.123 | v1.2.3 | EVENTO | Aplicación iniciada · Android 16 (API 36)",
        "2026-11-09 20:16:01.456 | v1.2.3 | INFO | Pantalla: BookOverview",
      ),
      visible,
    )
  }

  @Test
  fun `problems keeps AVISO and ERROR entries`() {
    val entries = listOf(
      "2026-11-09 20:15:32.123 | v1.2.3 | EVENTO | Aplicación iniciada",
      "2026-11-09 20:16:02.000 | v1.2.3 | AVISO | Algo raro",
      "2026-11-09 20:16:03.000 | v1.2.3 | ERROR | Algo falló",
    )

    val visible = filterEntriesByLevel(entries, LevelFilter.PROBLEMS)

    assertEquals(
      listOf(
        "2026-11-09 20:16:02.000 | v1.2.3 | AVISO | Algo raro",
        "2026-11-09 20:16:03.000 | v1.2.3 | ERROR | Algo falló",
      ),
      visible,
    )
  }

  @Test
  fun `a multiline entry is filtered by the severity of its header`() {
    val entries = listOf(
      "2026-11-09 20:16:03.000 | v1.2.3 | ERROR | Excepción no capturada en el hilo main:\n" +
        "  java.lang.IllegalStateException: boom\n" +
        "    at Foo.bar(Foo.kt:1)",
    )

    val visible = filterEntriesByLevel(entries, LevelFilter.EVENTS)

    assertEquals(emptyList<String>(), visible)
    assertEquals(entries, filterEntriesByLevel(entries, LevelFilter.PROBLEMS))
  }

  @Test
  fun `all keeps everything, including entries without a parsable severity`() {
    val entries = listOf(
      "2026-11-09 20:15:32.123 | v1.2.3 | EVENTO | Aplicación iniciada",
      "línea suelta sin encabezado",
    )

    assertEquals(entries, filterEntriesByLevel(entries, LevelFilter.ALL))
    assertEquals(
      listOf(entries[0]),
      filterEntriesByLevel(entries, LevelFilter.EVENTS),
    )
  }

  @Test
  fun `severity reads the third pipe separated field`() {
    assertEquals("ERROR", severityOf("2026-11-09 20:16:03.000 | v1.2.3 | ERROR | Algo falló"))
    assertEquals(null, severityOf("sin campos"))
  }

  @Test
  fun `copy and share content is redacted`() {
    val entries = listOf(
      "2026-11-09 20:16:03.000 | v1.2.3 | ERROR | " +
        "GET https://user:secret@books.example.com/dav/Dune.m4b?token=abc123",
      "2026-11-09 20:16:04.000 | v1.2.3 | ERROR | " +
        "Can't read content://com.android.externalstorage.documents/tree/primary%3ALibros",
    )

    val content = shareableDiagnosticContent(entries)

    assertEquals(false, content.contains("secret"))
    assertEquals(false, content.contains("token=abc123"))
    assertEquals(false, content.contains("Dune.m4b"))
    assertEquals(false, content.contains("content://"))
    assertEquals(true, content.contains("https://books.example.com"))
  }
}
