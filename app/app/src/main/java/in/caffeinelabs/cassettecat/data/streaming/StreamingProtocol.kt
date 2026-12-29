package `in`.caffeinelabs.cassettecat.data.streaming

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class StreamingProtocol { SUBSONIC, JELLYFIN }

/** Home network addresses get http://, as they rarely have a certificate; others get https://. */
fun completeServerUrl(input: String): String {
    val trimmed = input.trim()
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return trimmed
    }
    val hostAndPort = trimmed.substringBefore('/')
    val host = if (hostAndPort.startsWith("[")) {
        hostAndPort.substringAfter('[').substringBefore(']')
    } else {
        hostAndPort.substringBefore(':')
    }
    return (if (isHomeNetworkHost(host)) "http://" else "https://") + trimmed
}

/** Whether [url] leads to the home network, also through a name that only resolves to it. */
internal suspend fun isOnHomeNetwork(url: String): Boolean = withContext(Dispatchers.IO) {
    val host = url.toHttpUrlOrNull()?.host ?: return@withContext false
    if (isHomeNetworkHost(host)) return@withContext true
    if (blackoutActive) return@withContext false
    runCatching { InetAddress.getAllByName(host).any { isHomeNetworkHost(it.hostAddress.orEmpty()) } }.getOrDefault(false)
}

internal fun isHomeNetworkHost(host: String): Boolean {
    // A fully qualified name may end in a dot.
    val name = host.lowercase().removeSuffix(".")
    if (name == "localhost" || listOf(".local", ".lan", ".home.arpa", ".internal", ".localdomain").any(name::endsWith)) {
        return true
    }
    val ipv4 = name.split('.').map { it.toIntOrNull() }
    if (ipv4.size == 4 && ipv4.all { it != null && it in 0..255 }) {
        val (first, second) = ipv4.map { it!! }
        // 100.64.0.0/10 is shared address space, used by Tailscale.
        return first == 10 || first == 127 || (first == 172 && second in 16..31) || (first == 192 && second == 168) ||
            (first == 169 && second == 254) || (first == 100 && second in 64..127)
    }
    if (':' in name) {
        // IPv6 literals parse without a lookup.
        val address = runCatching { InetAddress.getByName(name) }.getOrNull() ?: return false
        // IPv4-mapped addresses come back as IPv4.
        if (address is Inet4Address) return isHomeNetworkHost(address.hostAddress.orEmpty())
        return address.isLoopbackAddress || address.isLinkLocalAddress || (address.address[0].toInt() and 0xfe) == 0xfc
    }
    // A single word only resolves locally.
    return '.' !in name
}
