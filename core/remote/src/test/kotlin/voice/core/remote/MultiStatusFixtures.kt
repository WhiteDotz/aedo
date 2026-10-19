package voice.core.remote

/** Builds a hacdias-style multistatus body for a collection and its children. */
internal object MultiStatusFixtures {

  data class Entry(
    val href: String,
    val collection: Boolean,
    val size: Long? = null,
  )

  fun multistatus(
    selfHref: String,
    children: List<Entry>,
  ): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8"?><D:multistatus xmlns:D="DAV:">""")
    append(response(Entry(selfHref, collection = true)))
    children.forEach { append(response(it)) }
    append("</D:multistatus>")
  }

  private fun response(entry: Entry): String = buildString {
    append("<D:response><D:href>").append(entry.href).append("</D:href><D:propstat><D:prop>")
    if (entry.collection) {
      append("<D:resourcetype><D:collection/></D:resourcetype>")
    } else {
      append("<D:resourcetype></D:resourcetype>")
      entry.size?.let { append("<D:getcontentlength>").append(it).append("</D:getcontentlength>") }
    }
    append("<D:getlastmodified>Sun, 18 Oct 2026 22:44:53 GMT</D:getlastmodified>")
    append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
  }
}
