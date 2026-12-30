package voice.core.logging.diagnostic

import java.io.File
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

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

  private val fileLock = ReentrantLock(true)
  private val queueLock = ReentrantLock()
  private val idle = queueLock.newCondition()
  private val pending = ArrayDeque<String>()
  private var draining = false
  private val writer = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "diagnostic-log-writer").apply { isDaemon = true }
  }

  /** Returns immediately: formatting stays here, disk append and rotation run on the single writer thread. */
  fun log(
    severity: String,
    message: String,
  ) {
    val entry = formatEntry(severity, message)
    queueLock.withLock {
      if (pending.size >= MAX_PENDING_ENTRIES) pending.removeFirst()
      pending.addLast(entry)
      if (!draining) {
        draining = true
        writer.execute(::drain)
      }
    }
  }

  /** A context event: screen opened, playback transition, sleep timer state, and so on. */
  fun event(message: String) {
    log(severity = SEVERITY_EVENT, message = message)
  }

  /** Waits until every entry logged before this call is on disk. */
  fun flush() {
    queueLock.withLock {
      while (draining || pending.isNotEmpty()) idle.await()
    }
  }

  /** The redacted entries, oldest first, one per line group (indented lines belong to the entry above). */
  fun entries(): List<String> {
    flush()
    val entries = fileLock.withLock {
      if (!file.exists()) return@withLock emptyList()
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
      entries
    }
    // Old versions wrote raw entries; redact on read too so copy/share never exposes them.
    return entries.map(DiagnosticRedaction::redact)
  }

  /** Everything on one string, redacted, for copying or sharing. */
  fun content(): String = entries().joinToString("\n")

  /** Drops both what is already on disk and entries still waiting for the writer. */
  fun clear() {
    fileLock.withLock {
      queueLock.withLock { pending.clear() }
      file.delete()
    }
  }

  private fun formatEntry(
    severity: String,
    message: String,
  ): String {
    val timestamp = TIMESTAMP_FORMAT.format(LocalDateTime.now(clock))
    val redactedMessage = DiagnosticRedaction.redact(message)
    // Continuation lines (stack traces) are indented so they stay part of the same entry.
    val indentedMessage = redactedMessage.lineSequence()
      .mapIndexed { index, line ->
        if (index == 0 || line.isBlank()) line else "  $line"
      }
      .joinToString("\n")
    return "$timestamp | v${versionName()} | $severity | $indentedMessage\n"
  }

  private fun drain() {
    try {
      while (true) {
        fileLock.withLock {
          val entry = queueLock.withLock {
            if (pending.isEmpty()) {
              draining = false
              idle.signalAll()
              return
            }
            pending.removeFirst()
          }
          try {
            appendAndRotate(entry)
          } catch (_: Throwable) {
            // a disk error must not wedge the writer; entries that cannot be written are dropped
          }
        }
      }
    } catch (_: Throwable) {
      queueLock.withLock {
        pending.clear()
        draining = false
        idle.signalAll()
      }
    }
  }

  private fun appendAndRotate(entry: String) {
    file.parentFile?.mkdirs()
    file.appendText(entry)
    rotateIfNeeded()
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
    private const val MAX_PENDING_ENTRIES = 512
  }
}
