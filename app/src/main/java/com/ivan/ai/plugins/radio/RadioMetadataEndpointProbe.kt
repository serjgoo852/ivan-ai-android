package com.ivan.ai.plugins.radio

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

/**
 * Bounded discovery of common public Icecast/Shoutcast status endpoints.
 * Supports HTTP and HTTPS stream origins, but refuses non-public DNS targets.
 * Redirects are disabled and response bodies are strictly size-limited.
 */
internal object RadioMetadataEndpointProbe {
    private const val CONNECT_TIMEOUT_MS = 1_800
    private const val READ_TIMEOUT_MS = 1_800
    private const val MAX_RESPONSE_BYTES = 64 * 1024

    private data class Candidate(val path: String, val source: MetadataSource)

    private val candidates = listOf(
        Candidate("/status-json.xsl", MetadataSource.ICECAST_JSON),
        Candidate("/stats?json=1", MetadataSource.SHOUTCAST_JSON)
    )

    internal fun isValidOrigin(streamUrl: String): Boolean {
        val uri = runCatching { URI(streamUrl.trim()) }.getOrNull() ?: return false
        return (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo.isNullOrBlank() &&
            uri.port in -1..65535 && uri.rawFragment.isNullOrBlank()
    }

    internal fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) return false

        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            return when {
                a == 0 || a == 10 || a == 127 -> false
                a == 100 && b in 64..127 -> false // shared address space
                a == 169 && b == 254 -> false // link-local
                a == 172 && b in 16..31 -> false
                a == 192 && (b == 0 || b == 168) -> false // IETF protocol assignments / private
                a == 192 && b == 0 && (bytes[2].toInt() and 0xff) == 2 -> false // TEST-NET-1
                a == 192 && b == 88 && (bytes[2].toInt() and 0xff) == 99 -> false // deprecated 6to4 relay anycast
                a == 198 && b in 18..19 -> false // benchmarking
                a == 198 && b == 51 && (bytes[2].toInt() and 0xff) == 100 -> false // TEST-NET-2
                a == 203 && b == 0 && (bytes[2].toInt() and 0xff) == 113 -> false // TEST-NET-3
                a >= 224 -> false // multicast and reserved
                else -> true
            }
        }
        // Only globally allocated unicast IPv6 space (2000::/3) is eligible.
        if (bytes.size != 16 || ((bytes[0].toInt() and 0xff) and 0xe0) != 0x20) return false
        // Exclude IPv6 documentation prefix 2001:db8::/32.
        if ((bytes[0].toInt() and 0xff) == 0x20 &&
            (bytes[1].toInt() and 0xff) == 0x01 &&
            (bytes[2].toInt() and 0xff) == 0x0d &&
            (bytes[3].toInt() and 0xff) == 0xb8
        ) return false
        return true
    }

    fun discover(streamUrl: String, stationName: String): Pair<String, MetadataSource>? {
        if (!isValidOrigin(streamUrl)) return null
        val origin = runCatching { URI(streamUrl.trim()) }.getOrNull() ?: return null
        val host = origin.host ?: return null
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return null
        if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) return null

        for (candidate in candidates) {
            val endpoint = runCatching {
                URI(origin.scheme.lowercase(), null, host, origin.port,
                    candidate.path.substringBefore('?'),
                    candidate.path.substringAfter('?', "").takeIf { candidate.path.contains('?') },
                    null
                ).toURL()
            }.getOrNull() ?: continue
            val connection = runCatching { endpoint.openConnection() as HttpURLConnection }.getOrNull() ?: continue
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "IvanAI-Radio/1.3")
                if (connection.responseCode !in 200..299) continue
                if (connection.contentLengthLong > MAX_RESPONSE_BYTES) continue
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_RESPONSE_BYTES) return@use ByteArray(0)
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                if (bytes.isEmpty()) continue
                val parsed = runCatching {
                    RadioJsonParser.parse(String(bytes, Charsets.UTF_8), stationName, candidate.source)
                }.getOrNull()
                if (parsed?.hasTrack == true) return endpoint.toString() to candidate.source
            } catch (_: Exception) {
                // Metadata discovery must never fail radio playback.
            } finally {
                connection.disconnect()
            }
        }
        return null
    }
}
