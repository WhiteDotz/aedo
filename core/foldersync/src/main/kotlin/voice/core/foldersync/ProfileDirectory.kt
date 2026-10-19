package voice.core.foldersync

import dev.zacsweers.metro.Inject
import voice.core.data.repo.RemoteSourceRepo
import voice.core.remote.RemoteCredentials
import voice.core.remote.syncUrl
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavException
import java.io.IOException

/** The profiles of a source are the collections under its sync path. */
@Inject
class ProfileDirectory(
  private val client: WebDavClient,
  private val sources: RemoteSourceRepo,
  private val credentials: RemoteCredentials,
) {

  /** Existing profile names, or an empty list when the sync collection does not exist yet. Throws on other errors. */
  suspend fun list(sourceId: String): List<String> {
    val source = sources.get(sourceId) ?: throw IOException("Unknown source $sourceId")
    val entries = try {
      client.list(source.syncUrl(), credentials.get(sourceId))
    } catch (e: WebDavException) {
      if (e.code == 404) return emptyList() else throw e
    }
    return entries.filter { it.isCollection && !it.name.startsWith(".") }.map { it.name }.sorted()
  }

  suspend fun create(
    sourceId: String,
    name: String,
  ) {
    require(isValidName(name)) { "Invalid profile name: '$name'" }
    val source = sources.get(sourceId) ?: throw IOException("Unknown source $sourceId")
    val url = source.syncUrl().newBuilder().addPathSegment(name.trim()).addPathSegment("").build()
    client.mkcol(url, credentials.get(sourceId))
  }

  companion object {
    const val MAX_LENGTH = 40

    fun isValidName(name: String): Boolean {
      val trimmed = name.trim()
      return trimmed.isNotEmpty() && trimmed.length <= MAX_LENGTH && !trimmed.contains('/') && !trimmed.contains('\\') &&
        !trimmed.startsWith(".")
    }
  }
}
