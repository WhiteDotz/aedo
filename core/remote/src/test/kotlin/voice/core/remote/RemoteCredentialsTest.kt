package voice.core.remote

import androidx.datastore.core.DataStore
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest
import org.junit.Test
import voice.core.remote.webdav.WebDavCredentials

class RemoteCredentialsTest {

  private class MemoryStore<T>(initial: T) : DataStore<T> {
    private val value = MutableStateFlow(initial)
    override val data: Flow<T> get() = value
    override suspend fun updateData(transform: suspend (t: T) -> T): T = value.updateAndGet { transform(it) }
  }

  private val credentials = RemoteCredentials(MemoryStore(emptyMap()))

  @Test
  fun `set then get returns the credential and clear removes it`() = runTest {
    credentials.get("src1").shouldBeNull()

    credentials.set("src1", "casa", "pw")
    credentials.get("src1") shouldBe WebDavCredentials("casa", "pw")

    credentials.clear("src1")
    credentials.get("src1").shouldBeNull()
  }
}
