package voice.core.foldersync

import dev.zacsweers.metro.Inject
import okhttp3.HttpUrl
import voice.core.data.repo.RemoteSourceRepo
import voice.core.logging.api.Logger
import voice.core.remote.RemoteCredentials
import voice.core.remote.syncUrl
import voice.core.remote.webdav.WebDavClient
import voice.core.remote.webdav.WebDavCredentials
import voice.core.remote.webdav.WebDavException
import java.io.IOException

/** Sidecars at `<source>/<syncPath>/<profile>/sync-<device>.json`, outside the read-only library tree. */
@Inject
class WebDavSyncStore(
  private val client: WebDavClient,
  private val sources: RemoteSourceRepo,
  private val credentials: RemoteCredentials,
) {

  suspend fun read(scope: SyncScope.Remote): Map<String, SyncFile>? {
    val (url, auth) = target(scope) ?: return null
    val entries = try {
      client.list(url, auth)
    } catch (e: WebDavException) {
      // no collection yet: the first write creates it
      return if (e.code == 404) emptyMap() else null.also { Logger.w(e, "Can't list $url") }
    } catch (e: IOException) {
      Logger.w(e, "Can't list $url")
      return null
    }
    return entries
      .filter { !it.isCollection && it.name.startsWith("sync-") && it.name.endsWith(".json") }
      .mapNotNull { entry ->
        val text = try {
          client.getText(entry.url, auth)
        } catch (e: IOException) {
          Logger.w(e, "Can't read ${entry.url}")
          null
        } ?: return@mapNotNull null
        // a device may be writing it right now
        parseSyncFile(text)?.let { entry.name to it }
      }
      .toMap()
  }

  suspend fun write(
    scope: SyncScope.Remote,
    name: String,
    file: SyncFile,
  ) {
    val (url, auth) = target(scope) ?: throw IOException("Unknown source ${scope.sourceId}")
    client.mkcol(url, auth)
    client.put(url.newBuilder().addPathSegment(name).build(), auth, file.encode().toByteArray())
  }

  private suspend fun target(scope: SyncScope.Remote): Pair<HttpUrl, WebDavCredentials?>? {
    val source = sources.get(scope.sourceId) ?: return null
    val url = source.syncUrl().newBuilder().addPathSegment(scope.profile).addPathSegment("").build()
    return url to credentials.get(scope.sourceId)
  }
}
