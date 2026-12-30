package voice.app

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraph
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import voice.core.data.store.DeviceLabelStore
import voice.core.data.store.RemoteCredentialStore
import java.io.File

@Suppress("SUSPICIOUS_UNUSED_MULTIBINDING")
@SingleIn(AppScope::class)
@DependencyGraph(scope = AppScope::class)
interface SecretStorePlacementGraph {
  fun inject(target: SecretStorePlacementTest)

  @Provides
  val application: Application get() = ApplicationProvider.getApplicationContext()
}

// A bare Application avoids App.onCreate building the production graph first: two DataStores must
// not be opened on the same file in one process.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SecretStorePlacementTest {

  @field:[Inject DeviceLabelStore]
  lateinit var deviceLabel: DataStore<String>

  @field:[Inject RemoteCredentialStore]
  lateinit var remoteCredentials: DataStore<Map<String, String>>

  @Test
  fun `secret stores are written under noBackupFilesDir`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val graph = createGraph<SecretStorePlacementGraph>()
    graph.inject(this@SecretStorePlacementTest)

    deviceLabel.updateData { "Pixel 7" }
    remoteCredentials.updateData { mapOf("src.user" to "ana") }

    listOf("deviceLabel", "remoteCredentials").forEach { name ->
      File(context.noBackupFilesDir, "datastore/$name").exists() shouldBe true
      File(context.filesDir, "datastore/$name").exists() shouldBe false
    }
  }
}
