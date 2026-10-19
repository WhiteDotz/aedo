package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.flow.Flow
import voice.core.data.remote.RemoteSource
import voice.core.data.repo.internals.dao.RemoteDao

@ContributesBinding(AppScope::class)
public class RemoteSourceRepoImpl
internal constructor(private val dao: RemoteDao) : RemoteSourceRepo {

  override fun flow(): Flow<List<RemoteSource>> = dao.sourcesFlow()

  override suspend fun all(): List<RemoteSource> = dao.sources()

  override suspend fun get(id: String): RemoteSource? = dao.source(id)

  override suspend fun put(source: RemoteSource) {
    dao.putSource(source)
  }

  override suspend fun delete(id: String) {
    dao.deleteAllBooks(id)
    dao.deleteSource(id)
  }
}
