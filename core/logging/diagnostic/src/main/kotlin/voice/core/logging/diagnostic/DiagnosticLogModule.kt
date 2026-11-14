package voice.core.logging.diagnostic

import android.app.Application
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import voice.core.common.AppInfoProvider
import java.io.File
import java.time.Clock

@ContributesTo(AppScope::class)
interface DiagnosticLogModule {

  @Provides
  @SingleIn(AppScope::class)
  fun diagnosticLog(
    application: Application,
    appInfoProvider: AppInfoProvider,
    clock: Clock,
  ): DiagnosticLog = DiagnosticLog(
    file = File(application.filesDir, DiagnosticLog.FILE_NAME),
    versionName = appInfoProvider::versionName,
    clock = clock,
  )
}
