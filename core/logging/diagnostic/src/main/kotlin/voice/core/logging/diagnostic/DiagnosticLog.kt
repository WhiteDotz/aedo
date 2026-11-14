package voice.core.logging.diagnostic

import java.io.File
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Persistent, size-capped log the user can share from Settings as a bug report. Lives in the app's
 * private storage, needs no network, and never grows unbounded: once it passes [MAX_LOG_BYTES]
 * the head is dropped and the most recent [KEEP_BYTES] are kept, always cutting at a line start.
 *
 * Every entry carries a local timestamp and the app version it was written by, so a log shared
 * after an update still says which build produced each line.
 */
class DiagnosticLog(
  private val file: File,
  private val versionName: () -> String,
  private val clock: Clock,
) {

  @Synchronized
  fun log(
    severity: String,
    message: String,
  ) {
    val timestamp = TIMESTAMP_FORMAT.format(LocalDateTime.now(clock))
    // Continuation lines (stack traces) are indented so they stay part of the same entry.
    val indentedMessage = message.lineSequence()
      .mapIndexed { index, line ->
        if (index == 0 || line.isBlank()) line else "  $line"
      }
      .joinToString("\n")
    file.parentFile?.mkdirs()
    file.appendText("$timestamp | v${versionName()} | $severity | $indentedMessage\n")
    rotateIfNeeded()
  }

  /** A context event: screen opened, playback transition, sleep timer state, and so on. */
  fun event(message: String) {
    log(severity = SEVERITY_EVENT, message = message)
  }

  /** The raw entries, oldest first, one per line group (indented lines belong to the entry above). */
  @Synchronized
  fun entries(): List<String> {
    if (!file.exists()) return emptyList()
    val entries = mutableListOf<String>()
    file.useLines { lines ->
      lines.forEach { line ->
        if (line.isBlank()) return@forEach
        if (line.startsWith("  ") && entries.isNotEmpty()) {
          entries[entries.size - 1] += "\n$line"
        } else {
          entries += line
        }
      }
    }
    return entries
  }

  /** Everything on one string, for copying or sharing. */
  @Synchronized
  fun content(): String = entries().joinToString("\n")

  @Synchronized
  fun clear() {
    file.delete()
  }

  private fun rotateIfNeeded() {
    val length = file.length()
    if (length <= MAX_LOG_BYTES) return
    val keepFrom = (length - KEEP_BYTES).coerceAtLeast(0).toInt()
    val text = file.readText()
    // Cut at the first line start inside the kept window, so no entry is left half-written.
    val cut = text.indexOf('\n', keepFrom)
    val kept = if (cut == -1) text else text.substring(cut + 1)
    val tempFile = File(file.parentFile, file.name + ".tmp")
    tempFile.writeText(kept)
    if (!tempFile.renameTo(file)) {
      tempFile.delete()
    }
  }

  companion object {
    const val FILE_NAME = "diagnostic.log"

    private val TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private const val SEVERITY_EVENT = "EVENTO"

    private const val MAX_LOG_BYTES = 300L * 1024
    private const val KEEP_BYTES = 150L * 1024
  }
}
