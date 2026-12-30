package voice.core.scanner

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import voice.core.initializer.AppInitializer

@ContributesIntoSet(AppScope::class)
public class MediaScanInitializer(private val mediaScanTrigger: MediaScanTrigger) : AppInitializer {

  /**
   * Waits for the first UI frame instead of scanning in `Application.onCreate`. A process started only
   * for a WorkManager download (or any background service) therefore does not perform a full SAF walk
   * before the worker's own completion scan; the first activity still gets the cold-start scan before
   * the overview's entry scan can run.
   */
  override fun onAppStart(application: Application) {
    if (Application.getProcessName() != application.packageName) return
    application.registerActivityLifecycleCallbacks(
      object : Application.ActivityLifecycleCallbacks {
        private var requested = false

        override fun onActivityStarted(activity: Activity) {
          if (requested) return
          requested = true
          application.unregisterActivityLifecycleCallbacks(this)
          mediaScanTrigger.scan()
        }

        override fun onActivityCreated(
          activity: Activity,
          savedInstanceState: Bundle?,
        ) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(
          activity: Activity,
          outState: Bundle,
        ) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
      },
    )
  }
}
