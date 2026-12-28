package com.ivan.ai.plugins.radio

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Bounded discovery of the two common public status endpoints.
 * Probes only the stream's HTTPS origin, never follows redirects, and accepts
 * a candidate only when the existing parser extracts a current track.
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

    fun discover(streamUrl: String, stationName: String): Pair<String, MetadataSource>? {
        val origin = runCatching { URI(streamUrl.trim()) }.getOrNull() ?: return null
        if (!origin.scheme.equals("https", true) || origin.host.isNullOrBlank() ||
            origin.userInfo != null || origin.port !in -1..65535
        ) return null

        for (candidate in candidates) {
            val endpoint = runCatching {
                URI("https", null, origin.host, origin.port, candidate.path.substringBefore('?'),
                    candidate.path.substringAfter('?', "").takeIf { candidate.path.contains('?') }, null).toURL()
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
                val declaredLength = connection.contentLengthLong
                if (declaredLength > MAX_RESPONSE_BYTES) continue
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
                val body = bytes.toString(Charsets.UTF_8)
                val parsed = runCatching { RadioJsonParser.parse(body, stationName, candidate.source) }.getOrNull()
                if (parsed?.hasTrack == true) return endpoint.toString() to candidate.source
            } catch (_: Exception) {
                // A failed candidate is not a playback failure; continue to the next known format.
            } finally {
                connection.disconnect()
            }
        }
        return null
    }
}
