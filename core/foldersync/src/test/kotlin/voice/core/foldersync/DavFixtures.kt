package voice.core.foldersync

internal fun multistatus(
  selfHref: String,
  children: List<Pair<String, Boolean>>,
): String = buildString {
  append("""<?xml version="1.0" encoding="UTF-8"?><D:multistatus xmlns:D="DAV:">""")
  append(response(selfHref, collection = true))
  children.forEach { (href, collection) -> append(response(href, collection)) }
  append("</D:multistatus>")
}

private fun response(
  href: String,
  collection: Boolean,
): String = buildString {
  append("<D:response><D:href>").append(href).append("</D:href><D:propstat><D:prop>")
  append(
    if (collection) {
      "<D:resourcetype><D:collection/></D:resourcetype>"
    } else {
      "<D:resourcetype></D:resourcetype><D:getcontentlength>2</D:getcontentlength>"
    },
  )
  append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
}
