package voice.core.remote.webdav

import okhttp3.HttpUrl
import java.time.Instant

/**
 * One child of a listed collection.
 *
 * @param url the absolute url of the entry, as the server encodes it
 * @param name the last path segment, percent-decoded (`El túnel [B0DNNQXDDM]`); what a downloaded file is named
 * @param sizeBytes `getcontentlength`, null for collections or servers that don't report it
 * @param modifiedAt `getlastmodified`, null when missing or unparsable
 */
public data class DavEntry(
  val url: HttpUrl,
  val name: String,
  val isCollection: Boolean,
  val sizeBytes: Long?,
  val modifiedAt: Instant?,
)
