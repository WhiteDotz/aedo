package voice.core.ui

import android.app.Application
import coil.Coil
import coil.ImageLoader
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import voice.core.initializer.AppInitializer

@ContributesIntoSet(AppScope::class)
class UIAppStartInitializer(private val themeModeState: ThemeModeState) : AppInitializer {

  override fun onAppStart(application: Application) {
    // Background processes (download workers, playback without UI) do not need Coil or the theme.
    // Skipping them avoids blocking their startup on the theme store read.
    if (Application.getProcessName() != application.packageName) return
    Coil.setImageLoader(
      ImageLoader.Builder(application)
        .addLastModifiedToFileCacheKey(false)
        .build(),
    )
    themeModeState.start()
  }
}
