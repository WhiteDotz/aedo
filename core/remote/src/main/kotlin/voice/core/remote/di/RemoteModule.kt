package voice.core.remote.di

import android.app.Application
import androidx.work.WorkManager
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides

@ContributesTo(AppScope::class)
public interface RemoteModule {

  @Provides
  private fun workManager(application: Application): WorkManager = WorkManager.getInstance(application)
}
