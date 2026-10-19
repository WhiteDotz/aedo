package voice.core.remote.download

import androidx.datastore.core.DataStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import voice.core.data.remote.DownloadState
import voice.core.data.repo.RemoteBookRepo

@RunWith(AndroidJUnit4::class)
class DownloadSchedulerTest {

  private class MemoryStore<T>(initial: T) : DataStore<T> {
    private val value = MutableStateFlow(initial)
    override val data: Flow<T> get() = value
    override suspend fun updateData(transform: suspend (t: T) -> T): T = value.updateAndGet { transform(it) }
  }

  private val books = mockk<RemoteBookRepo>(relaxUnitFun = true)
  private lateinit var workManager: WorkManager

  @Before
  fun setUp() {
    WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    workManager = WorkManager.getInstance(ApplicationProvider.getApplicationContext())
  }

  @Test
  fun `enqueue uses the unmetered constraint by default and marks the book Queued`() = runTest {
    val scheduler = DownloadScheduler(workManager, MemoryStore(true), books)

    scheduler.enqueue("src1", "El túnel [B0DNNQXDDM]")

    val info = workManager.getWorkInfosForUniqueWork(scheduler.workName("src1", "El túnel [B0DNNQXDDM]")).get().single()
    info.state shouldBe WorkInfo.State.ENQUEUED
    info.constraints.requiredNetworkType shouldBe NetworkType.UNMETERED
    coVerify { books.setState("src1", "El túnel [B0DNNQXDDM]", DownloadState.Queued, null) }
  }

  @Test
  fun `enqueue uses the connected constraint when wifi only is off`() = runTest {
    val scheduler = DownloadScheduler(workManager, MemoryStore(false), books)

    scheduler.enqueue("src1", "A")

    workManager.getWorkInfosForUniqueWork(scheduler.workName("src1", "A")).get().single().constraints.requiredNetworkType shouldBe
      NetworkType.CONNECTED
  }

  @Test
  fun `cancel removes the work and marks the book NotDownloaded`() = runTest {
    val scheduler = DownloadScheduler(workManager, MemoryStore(true), books)
    scheduler.enqueue("src1", "A")

    scheduler.cancel("src1", "A")

    workManager.getWorkInfosForUniqueWork(scheduler.workName("src1", "A")).get().single().state shouldBe WorkInfo.State.CANCELLED
    coVerify { books.setState("src1", "A", DownloadState.NotDownloaded, null) }
  }
}
