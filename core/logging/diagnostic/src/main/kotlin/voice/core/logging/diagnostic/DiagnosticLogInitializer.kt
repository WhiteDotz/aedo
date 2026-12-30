package voice.core.logging.diagnostic

import android.app.Application
import android.os.Build
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import voice.core.initializer.AppInitializer
import voice.core.logging.api.Logger
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Installs the persistent diagnostic log at app start: every [Logger] entry of Info or worse is
 * captured to disk, and uncaught exceptions are recorded before the default handler runs, so a
 * crash on a build shared with a tester can still be reported from Settings.
 */
@ContributesIntoSet(AppScope::class)
@Inject
class DiagnosticLogInitializer(private val diagnosticLog: DiagnosticLog) : AppInitializer {

  override fun onAppStart(application: Application) {
    Logger.install(DiagnosticLogWriter(diagnosticLog))

    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    if (previousHandler !is DiagnosticUncaughtExceptionHandler) {
      Thread.setDefaultUncaughtExceptionHandler(
        DiagnosticUncaughtExceptionHandler(diagnosticLog, previousHandler),
      )
    }

    diagnosticLog.event(
      "Aplicación iniciada · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
        "${Build.MANUFACTURER} ${Build.MODEL}",
    )
  }
}

private class DiagnosticUncaughtExceptionHandler(
  private val diagnosticLog: DiagnosticLog,
  private val delegate: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

  override fun uncaughtException(
    thread: Thread,
    throwable: Throwable,
  ) {
    // The process usually dies right after this: writing must be synchronous, and a failure while
    // logging must never swallow the crash itself.
    try {
      val sw = StringWriter(256)
      val pw = PrintWriter(sw, false)
      throwable.printStackTrace(pw)
      pw.flush()
      diagnosticLog.log(
        severity = "ERROR",
        message = "Excepción no capturada en el hilo ${thread.name}:\n$sw",
      )
      // logging is asynchronous now: wait for the writer before the process dies
      diagnosticLog.flush()
    } catch (_: Exception) {
      // fall through to the delegate
    }
    delegate?.uncaughtException(thread, throwable)
  }
}
