package voice.features.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.BookId
import voice.core.data.repo.ChapterNameOverrideRepo
import voice.core.playback.CurrentBookResolver
import voice.core.playback.notification.MainActivityIntentProvider
import voice.core.playback.playstate.PlayStateManager
import voice.features.widget.config.WidgetConfigStore

@RunWith(AndroidJUnit4::class)
class WidgetUpdaterTest {

  @Test
  fun `no widget means no book, seek or preference reads`() = runTest {
    val context: Context = ApplicationProvider.getApplicationContext()
    val currentBookResolver = mockk<CurrentBookResolver>()
    val chapterNameOverrideRepo = mockk<ChapterNameOverrideRepo>()
    val currentBookStore = mockk<DataStore<BookId?>>()
    val seekTimeStore = mockk<DataStore<Int>>()
    val configStore = mockk<WidgetConfigStore>()
    val mainActivityIntentProvider = mockk<MainActivityIntentProvider>()
    val updater = WidgetUpdater(
      context = context,
      currentBookResolver = currentBookResolver,
      chapterNameOverrideRepo = chapterNameOverrideRepo,
      currentBookStore = currentBookStore,
      seekTimeStore = seekTimeStore,
      configStore = configStore,
      playStateManager = PlayStateManager(),
      mainActivityIntentProvider = mainActivityIntentProvider,
    )

    updater.updateNow()

    verify(exactly = 0) { currentBookStore.data }
    verify(exactly = 0) { seekTimeStore.data }
    verify(exactly = 0) { chapterNameOverrideRepo.overridesForBook(any()) }
    verify(exactly = 0) { configStore.getAlpha(any()) }
  }
}
