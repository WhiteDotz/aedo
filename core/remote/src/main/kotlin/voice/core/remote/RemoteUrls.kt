package voice.core.remote

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import voice.core.data.remote.RemoteBook
import voice.core.data.remote.RemoteSource

/** `<baseUrl>/<libraryPath>/`, the read-only library collection. */
public fun RemoteSource.libraryUrl(): HttpUrl = collectionUrl(libraryPath)

/** `<baseUrl>/<syncPath>/`, where every profile has its sidecar collection. */
public fun RemoteSource.syncUrl(): HttpUrl = collectionUrl(syncPath)

/** `<library>/<book folder>/<image>`: the sibling artwork [RemoteLibraryCrawler] listed, or null when there is none. */
public fun RemoteBook.coverUrl(source: RemoteSource): HttpUrl? {
  val cover = coverPath ?: return null
  return source.libraryUrl().newBuilder()
    .addPathSegment(relativePath)
    .addPathSegment(cover)
    .build()
}

private fun RemoteSource.collectionUrl(path: String): HttpUrl {
  val builder = baseUrl.toHttpUrl().newBuilder()
  path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
  // a trailing slash: servers answer PROPFIND on the collection, not on a redirect
  builder.addPathSegment("")
  return builder.build()
}
