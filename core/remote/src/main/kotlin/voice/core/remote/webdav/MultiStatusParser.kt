package voice.core.remote.webdav

import okhttp3.HttpUrl
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads a `207 Multi-Status` body (RFC 4918) into [DavEntry]s, whatever prefix the server gives the `DAV:` namespace.
 * The entry for the requested collection itself is left out.
 */
internal object MultiStatusParser {

  fun parse(
    xml: String,
    requestUrl: HttpUrl,
  ): List<DavEntry> {
    val document = documentBuilderFactory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    return document.documentElement.children("response")
      .mapNotNull { response -> response.toEntry(requestUrl) }
  }

  private fun Element.toEntry(requestUrl: HttpUrl): DavEntry? {
    val href = children("href").firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val url = requestUrl.resolve(href) ?: return null
    if (url.encodedPath.trimEnd('/') == requestUrl.encodedPath.trimEnd('/')) return null
    val props = children("propstat").flatMap { it.children("prop") }
    val isCollection = props.any { prop ->
      prop.children("resourcetype").any { it.children("collection").isNotEmpty() }
    }
    val size = props.firstNotNullOfOrNull { it.children("getcontentlength").firstOrNull()?.textContent?.trim()?.toLongOrNull() }
    val modified = props.firstNotNullOfOrNull { prop ->
      prop.children("getlastmodified").firstOrNull()?.textContent?.trim()?.let { text ->
        runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
      }
    }
    val name = url.pathSegments.lastOrNull { it.isNotEmpty() } ?: return null
    return DavEntry(url = url, name = name, isCollection = isCollection, sizeBytes = size, modifiedAt = modified)
  }

  private fun Element.children(localName: String): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length)
      .map(nodes::item)
      .filter { it.nodeType == Node.ELEMENT_NODE && (it.localName ?: it.nodeName.substringAfter(':')) == localName }
      .map { it as Element }
  }

  private val documentBuilderFactory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    // the body comes from a server the listener configured, but never let it pull in external entities
    setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    isXIncludeAware = false
    isExpandEntityReferences = false
  }
}
