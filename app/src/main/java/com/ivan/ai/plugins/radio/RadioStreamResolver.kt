package com.ivan.ai.plugins.radio

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Resolves public HTTP/HTTPS radio streams and common directory playlists before
 * MediaPlayer receives the final audio URL. Every initial URL and redirect is validated.
 * HLS manifests are intentionally passed through to MediaPlayer.
 */
internal object RadioStreamResolver {
    data class Resolved(
        val url: String,
        val redirectCount: Int,
        val playlistDepth: Int,
        val contentType: String,
        val responseCode: Int,
        val originalUrl: String,
        val requestHeaders: Map<String, String>,
        val firstByteReceived: Boolean = false,
        val firstByteProbeMs: Long = 0L,
        val firstByteProbeError: String? = null
    )

    private class ResolveFailure(val category: String, message: String, cause: Throwable? = null) :
        IOException(message, cause)

    fun resolve(input: String): Resolved {
        val originalUrl = validatePlaybackUrl(input)
        var current = originalUrl
        var redirects = 0
        var playlists = 0
        val deadlineNanos = System.nanoTime() + MAX_RESOLVE_TIME_MS * 1_000_000L
        while (true) {
            val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) throw ResolveFailure("NETWORK_TLS", "Таймаут сетевого разрешения потока.")
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = minOf(CONNECT_TIMEOUT_MS, remainingMs)
                readTimeout = minOf(READ_TIMEOUT_MS, remainingMs)
                instanceFollowRedirects = false
                requestMethod = "GET"
                REQUEST_HEADERS.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            try {
                val code = connection.responseCode
                val responseHost = URL(current).host
                val responseType = connection.contentType.orEmpty().substringBefore(';').replace(Regex("[\\r\\n]"), "")
                Log.i(
                    TAG,
                    "HTTP_RESPONSE code=$code contentType=$responseType host=$responseHost " +
                        "contentLength=${connection.contentLengthLong} acceptRanges=${connection.getHeaderField("Accept-Ranges").orEmpty()}"
                )
                if (code in REDIRECT_CODES) {
                    if (++redirects > MAX_REDIRECTS) throw ResolveFailure("REDIRECT", "Слишком много HTTP-редиректов (>$MAX_REDIRECTS).")
                    val location = connection.getHeaderField("Location")
                        ?: throw ResolveFailure("REDIRECT", "HTTP $code без заголовка Location.")
                    val nextUrl = try {
                        validatePlaybackUrl(URL(URL(current), location).toExternalForm())
                    } catch (e: IOException) {
                        throw ResolveFailure("REDIRECT", "Небезопасный или некорректный адрес HTTP-редиректа.", e)
                    }
                    Log.i(TAG, "HTTP_REDIRECT code=$code count=$redirects fromHost=$responseHost toHost=${URL(nextUrl).host}")
                    current = nextUrl
                    continue
                }
                if (code !in 200..299) {
                    throw ResolveFailure("HTTP_STATUS", "Сервер вернул HTTP $code ${connection.responseMessage.orEmpty()}".trim())
                }

                val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
                val path = URL(current).path.lowercase()
                val playlistMime = type.contains("mpegurl") || type.contains("scpls") ||
                    type.contains("xspf") || type.contains("asx")
                val playlistPath = path.endsWith(".m3u") || path.endsWith(".m3u8") ||
                    path.endsWith(".pls") || path.endsWith(".asx")
                val inspectBody = playlistMime || playlistPath || type.startsWith("text/") || type.contains("xml")
                if (!inspectBody) {
                    if (!type.startsWith("audio/")) {
                        throw ResolveFailure("CONTENT_TYPE", contentTypeFailure(type))
                    }
                    val probeStartedAt = System.nanoTime()
                    val probeResult = runCatching {
                        val probeRemainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
                        if (probeRemainingMs <= 0) throw SocketTimeoutException("Resolve deadline reached before first-byte probe.")
                        connection.readTimeout = minOf(FIRST_BYTE_PROBE_TIMEOUT_MS, probeRemainingMs)
                        connection.inputStream.use { it.read() >= 0 }
                    }
                    val probeMs = (System.nanoTime() - probeStartedAt) / 1_000_000L
                    val firstByteReceived = probeResult.getOrDefault(false)
                    val probeError = probeResult.exceptionOrNull()?.javaClass?.simpleName
                    Log.i(
                        TAG,
                        "STREAM_FIRST_BYTE host=$responseHost received=$firstByteReceived elapsedMs=$probeMs " +
                            "error=${probeError ?: "none"}"
                    )
                    return Resolved(
                        current, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS,
                        firstByteReceived, probeMs, probeError
                    )
                }

                val body = connection.inputStream.use { readLimited(it, MAX_PLAYLIST_BYTES, deadlineNanos) }
                    .toString(Charsets.UTF_8)
                val lines = body.lineSequence().map { it.trim().removePrefix("﻿") }
                    .filter { it.isNotBlank() }.toList()

                // HLS is a segment/variant manifest, not a simple station URL list.
                if (lines.any { it.startsWith("#EXT-X-", true) }) {
                    return Resolved(current, redirects, playlists, type.ifBlank { "application/vnd.apple.mpegurl" }, code, originalUrl, REQUEST_HEADERS)
                }
                val candidate = firstPlaylistEntry(body)
                if (candidate != null) {
                    if (++playlists > MAX_PLAYLIST_DEPTH) throw ResolveFailure("PLAYLIST_PARSE", "Слишком много вложенных плейлистов.")
                    current = validatePlaybackUrl(URL(URL(current), candidate).toExternalForm())
                    Log.i(TAG, "PLAYLIST_RESOLVED depth=$playlists host=${URL(current).host}")
                    continue
                }
                if (type.contains("html") || body.trimStart().startsWith("<!doctype html", true) ||
                    body.trimStart().startsWith("<html", true)) {
                    Log.w(TAG, "STREAM_RESOLVE_FAILURE category=PLAYLIST_PARSE host=$responseHost reason=html_response; fallback=original_url")
                    return Resolved(originalUrl, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
                }
                if (playlistMime || playlistPath) {
                    Log.w(TAG, "STREAM_RESOLVE_FAILURE category=PLAYLIST_PARSE host=$responseHost reason=no_valid_entry; fallback=original_url")
                    return Resolved(originalUrl, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
                }
                if (!type.startsWith("audio/")) throw ResolveFailure("CONTENT_TYPE", contentTypeFailure(type))
                return Resolved(current, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
            } catch (e: ResolveFailure) {
                Log.w(TAG, "STREAM_RESOLVE_FAILURE category=${e.category} host=${runCatching { URL(current).host }.getOrDefault("unknown")} message=${e.message}")
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "STREAM_RESOLVE_FAILURE category=NETWORK_TLS host=${runCatching { URL(current).host }.getOrDefault("unknown")} exception=${e.javaClass.simpleName} message=${e.message}")
                throw ResolveFailure("NETWORK_TLS", "Сетевая/TLS-ошибка при разрешении радиопотока: ${e.javaClass.simpleName}.", e)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun contentTypeFailure(type: String): String {
        val shown = type.ifBlank { "не указан сервером" }
        return "Неподходящий Content-Type: $shown. Ожидался прямой аудиопоток audio/*."
    }

    private fun firstPlaylistEntry(body: String): String? {
        val trimmed = body.trimStart().removePrefix("﻿")
        if (trimmed.startsWith("[playlist]", true)) {
            return Regex("""(?im)^File\d+\s*=\s*([^\s]+)""").find(body)?.groupValues?.get(1)
        }
        if (trimmed.startsWith("<")) {
            return Regex("""(?i)href\s*=\s*["']([^"']+)["']""").find(body)?.groupValues?.get(1)
                ?: Regex("""(?is)<location>\s*([^<]+)\s*</location>""").find(body)?.groupValues?.get(1)?.trim()
        }
        return body.lineSequence()
            .map { it.trim().removePrefix("﻿") }
            .firstOrNull { it.isNotBlank() && !it.startsWith("#") && it.startsWith("http", true) }
    }

    /** True for syntactically valid HTTP/HTTPS stream URLs. */
    fun isValidPlaybackUrl(value: String): Boolean = runCatching { validatePlaybackUrl(value) }.isSuccess

    private fun validatePlaybackUrl(value: String): String {
        val uri = runCatching { URI(value.trim()) }.getOrNull()
            ?: throw ResolveFailure("URL_VALIDATION", "Некорректный URL аудиопотока.")
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank() || uri.userInfo != null || uri.port !in -1..65535) {
            throw ResolveFailure("URL_VALIDATION", "Некорректный URL аудиопотока.")
        }
        if (scheme != "http" && scheme != "https") {
            throw ResolveFailure("URL_VALIDATION", "Разрешены только HTTP- и HTTPS-аудиопотоки.")
        }
        return uri.toASCIIString()
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int, deadlineNanos: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (output.size() < maxBytes) {
            if (System.nanoTime() >= deadlineNanos) throw SocketTimeoutException("Таймаут чтения плейлиста.")
            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private val REQUEST_HEADERS = linkedMapOf(
        "User-Agent" to "IvanAI-Radio/1.4",
        "Accept" to "audio/*, application/vnd.apple.mpegurl, application/x-mpegURL, */*",
        "Icy-MetaData" to "0"
    )
    private const val TAG = "IvanRadioPlugin"
    private const val MAX_RESOLVE_TIME_MS = 9_000L
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val FIRST_BYTE_PROBE_TIMEOUT_MS = 2_000
    private const val MAX_REDIRECTS = 8
    private const val MAX_PLAYLIST_DEPTH = 4
    private const val MAX_PLAYLIST_BYTES = 64 * 1024
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
