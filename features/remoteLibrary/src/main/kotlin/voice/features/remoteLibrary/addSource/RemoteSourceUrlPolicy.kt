package voice.features.remoteLibrary.addSource

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

public enum class RemoteUrlError {
  Invalid,
  CredentialsInUrl,
  InsecureHttp,
}

internal sealed interface RemoteUrlResult {
  data class Valid(val base: HttpUrl) : RemoteUrlResult

  data class Invalid(val error: RemoteUrlError) : RemoteUrlResult
}

/**
 * WebDAV address policy:
 * - HTTPS is allowed to any host.
 * - Plain HTTP is only allowed for private LAN/CGNAT/tailnet literals, localhost and LAN-only
 *   hostnames (single-label names and `.local`, `.lan`, `.home`, `.internal`, `.localhost`).
 *   A public host over HTTP is rejected.
 * - URLs with embedded username/password are rejected; credentials go in the dedicated fields.
 * - Scheme-less input defaults to HTTP for private/local hosts (preserves the house server UX)
 *   and to HTTPS for public hosts (secure default).
 */
internal object RemoteSourceUrlPolicy {

  fun normalize(input: String): RemoteUrlResult {
    val typed = input.trim()
    if (typed.isEmpty()) return RemoteUrlResult.Invalid(RemoteUrlError.Invalid)
    val explicitScheme = SCHEME_PREFIX.find(typed)?.groupValues?.get(1)?.lowercase()
    if (explicitScheme != null && explicitScheme != "http" && explicitScheme != "https") {
      return RemoteUrlResult.Invalid(RemoteUrlError.Invalid)
    }
    val withoutScheme = if (explicitScheme != null) typed.substringAfter("://") else typed
    val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.contains('@')) {
      return RemoteUrlResult.Invalid(RemoteUrlError.CredentialsInUrl)
    }
    val host = extractHost(authority)
    if (host.isBlank()) return RemoteUrlResult.Invalid(RemoteUrlError.Invalid)
    val scheme = when (explicitScheme) {
      "http", "https" -> explicitScheme
      else -> if (isPrivateHttpHost(host)) "http" else "https"
    }
    val candidate = if (explicitScheme == null) "$scheme://$typed" else typed
    val url = candidate.toHttpUrlOrNull() ?: return RemoteUrlResult.Invalid(RemoteUrlError.Invalid)
    if (url.scheme != "http" && url.scheme != "https") {
      return RemoteUrlResult.Invalid(RemoteUrlError.Invalid)
    }
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
      return RemoteUrlResult.Invalid(RemoteUrlError.CredentialsInUrl)
    }
    if (url.scheme == "http" && !isPrivateHttpHost(url.host)) {
      return RemoteUrlResult.Invalid(RemoteUrlError.InsecureHttp)
    }
    return RemoteUrlResult.Valid(url.newBuilder().query(null).fragment(null).build())
  }

  internal fun isPrivateHttpHost(host: String): Boolean {
    val normalized = host.trim().trimEnd('.').lowercase()
    if (normalized.isEmpty()) return false
    if (normalized == "localhost" || normalized.endsWith(".localhost")) return true
    if (normalized.endsWith(".local") ||
      normalized.endsWith(".lan") ||
      normalized.endsWith(".home") ||
      normalized.endsWith(".internal")
    ) {
      return true
    }
    // A single label (no dot, no colon) cannot be a public DNS name in practice; it is a LAN name.
    if (!normalized.contains('.') && !normalized.contains(':')) return true
    parseIpv4(normalized)?.let { return isPrivateIpv4(it) }
    if (normalized.contains(':')) return isPrivateIpv6(normalized)
    return false
  }

  private fun extractHost(authority: String): String {
    return if (authority.startsWith("[")) {
      authority.substringAfter('[').substringBefore(']')
    } else {
      authority.substringBefore(':')
    }
  }

  private fun parseIpv4(host: String): IntArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    parts.forEachIndexed { index, part ->
      if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
      val value = part.toIntOrNull() ?: return null
      if (value !in 0..255) return null
      octets[index] = value
    }
    return octets
  }

  private fun isPrivateIpv4(octets: IntArray): Boolean {
    val first = octets[0]
    val second = octets[1]
    return first == 10 ||
      (first == 172 && second in 16..31) ||
      (first == 192 && second == 168) ||
      (first == 100 && second in 64..127) ||
      first == 127 ||
      (first == 169 && second == 254)
  }

  private fun isPrivateIpv6(host: String): Boolean {
    val clean = host.removePrefix("[").removeSuffix("]").substringBefore('%')
    if (!IPV6_LITERAL.matches(clean)) return false
    val address = runCatching { InetAddress.getByName(clean) }.getOrNull() ?: return false
    val bytes = address.address
    if (bytes.size == 4) {
      return isPrivateIpv4(IntArray(4) { bytes[it].toInt() and 0xFF })
    }
    if (bytes.size != 16) return false
    val isMappedIpv4 = bytes.take(10).all { it.toInt() == 0 } &&
      (bytes[10].toInt() and 0xFF) == 0xFF &&
      (bytes[11].toInt() and 0xFF) == 0xFF
    if (isMappedIpv4) {
      return isPrivateIpv4(IntArray(4) { bytes[12 + it].toInt() and 0xFF })
    }
    if (bytes.take(15).all { it.toInt() == 0 } && bytes[15].toInt() == 1) return true
    val first = bytes[0].toInt() and 0xFF
    val second = bytes[1].toInt() and 0xFF
    val uniqueLocal = (first and 0xFE) == 0xFC
    val linkLocal = first == 0xFE && (second and 0xC0) == 0x80
    return uniqueLocal || linkLocal
  }

  private val SCHEME_PREFIX = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*)://""")
  private val IPV6_LITERAL = Regex("""[0-9a-fA-F:.]+""")
}
