package voice.core.logging.diagnostic

import voice.core.logging.api.LogWriter
import voice.core.logging.api.Logger

/**
 * Bridges the app-wide [Logger] into the persistent [DiagnosticLog]. Verbose and Debug are skipped:
 * they fire several times per second during playback and would rotate the useful context away.
 */
internal class DiagnosticLogWriter(private val diagnosticLog: DiagnosticLog) : LogWriter {

  override fun log(
    severity: Logger.Severity,
    message: String,
    throwable: Throwable?,
  ) {
    val label = when (severity) {
      Logger.Severity.Verbose, Logger.Severity.Debug -> return
      Logger.Severity.Info -> "INFO"
      Logger.Severity.Warn -> "AVISO"
      Logger.Severity.Error -> "ERROR"
    }
    diagnosticLog.log(severity = label, message = message)
  }
}
