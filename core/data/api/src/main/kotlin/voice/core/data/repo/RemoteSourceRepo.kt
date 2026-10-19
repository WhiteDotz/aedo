package voice.core.data.repo

import kotlinx.coroutines.flow.Flow
import voice.core.data.remote.RemoteSource

public interface RemoteSourceRepo {
  public fun flow(): Flow<List<RemoteSource>>

  public suspend fun all(): List<RemoteSource>

  public suspend fun get(id: String): RemoteSource?

  public suspend fun put(source: RemoteSource)

  public suspend fun delete(id: String)
}
