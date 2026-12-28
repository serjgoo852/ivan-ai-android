package com.ivan.ai.plugins.radio

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Resolves verified radio redirects and common radio directory playlists before MediaPlayer receives
 * the final audio URL. HLS manifests are intentionally passed through to MediaPlayer.
 */
internal object RadioStreamResolver {
    data class Resolved(
        val url: String,
        val redirectCount: Int,
        val playlistDepth: Int,
        val contentType: String,
        val responseCode: Int,
        val originalUrl: String,
        val requestHeaders: Map<String, String>
    )

    fun resolve(input: String, stationName: String? = null): Resolved {
        val inputUri = runCatching { URI(input.trim()) }.getOrNull()
        val allowedHttpHost = inputUri?.takeIf {
            it.scheme.equals("http", true) &&
                !stationName.isNullOrBlank() &&
                RadioStation.isAllowedHttpPlaybackHost(stationName, it.host.orEmpty())
        }?.host
        val originalUrl = validateStreamUrl(input, allowedHttpHost)
        var current = originalUrl
        var redirects = 0
        var playlists = 0
        val deadlineNanos = System.nanoTime() + MAX_RESOLVE_TIME_MS * 1_000_000L
        while (true) {
            val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) throw SocketTimeoutException("Превышено время разрешения редиректов/плейлиста.")
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = minOf(CONNECT_TIMEOUT_MS, remainingMs)
                readTimeout = minOf(READ_TIMEOUT_MS, remainingMs)
                instanceFollowRedirects = false
                requestMethod = "GET"
                REQUEST_HEADERS.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            try {
                Log.i(TAG, "HTTP_REQUEST scheme=${URL(current).protocol} endpoint=${endpointLabel(current)}")
                val code = try {
                    connection.responseCode
                } catch (error: IOException) {
                    throw IOException(
                        "Сбой при ожидании HTTP-ответа от ${endpointLabel(current)}: ${error.javaClass.simpleName}: ${error.message.orEmpty()}",
                        error
                    )
                }
                Log.i(TAG, "HTTP_RESPONSE code=$code contentType=${connection.contentType.orEmpty()} host=${URL(current).host}")
                if (code in REDIRECT_CODES) {
                    if (++redirects > MAX_REDIRECTS) throw IOException("Слишком много HTTP-редиректов (>$MAX_REDIRECTS).")
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("HTTP $code без заголовка Location.")
                    current = validateStreamUrl(URL(URL(current), location).toExternalForm(), allowedHttpHost)
                    Log.i(TAG, "HTTP_REDIRECT code=$code count=$redirects host=${URL(current).host}")
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("Сервер вернул HTTP $code ${connection.responseMessage.orEmpty()}".trim())
                }

                val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
                val path = URL(current).path.lowercase()
                val playlistMime = type.contains("mpegurl") || type.contains("scpls") ||
                    type.contains("xspf") || type.contains("asx")
                val playlistPath = path.endsWith(".m3u") || path.endsWith(".m3u8") ||
                    path.endsWith(".pls") || path.endsWith(".asx")
                val inspectBody = playlistMime || playlistPath || type.startsWith("text/") || type.contains("xml")
                if (!inspectBody) {
                    if (type.startsWith("audio/")) {
                        return Resolved(current, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
                    }
                    if (type in GENERIC_BINARY_MIME_TYPES) {
                        val prefix = connection.inputStream.use { readLimited(it, AUDIO_SIGNATURE_BYTES, deadlineNanos) }
                        if (RadioAudioFileValidator.isSupported(type, prefix)) {
                            return Resolved(current, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
                        }
                    }
                    throw IOException(contentTypeFailure(type))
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
                    if (++playlists > MAX_PLAYLIST_DEPTH) throw IOException("Слишком много вложенных плейлистов.")
                    current = validateStreamUrl(URL(URL(current), candidate).toExternalForm(), allowedHttpHost)
                    Log.i(TAG, "PLAYLIST_RESOLVED depth=$playlists host=${URL(current).host}")
                    continue
                }
                if (type.contains("html") || body.trimStart().startsWith("<!doctype html", true) ||
                    body.trimStart().startsWith("<html", true)) {
                    throw IOException("Вместо аудио/плейлиста сервер вернул HTML-страницу.")
                }
                if (playlistMime || playlistPath) {
                    throw IOException("Плейлист не содержит пригодной ссылки на прямой аудиопоток.")
                }
                if (!type.startsWith("audio/")) throw IOException(contentTypeFailure(type))
                return Resolved(current, redirects, playlists, type, code, originalUrl, REQUEST_HEADERS)
            } finally {
                connection.disconnect()
            }
        }
    }

    /** Host, optional port and path only; never expose URL query parameters in diagnostics. */
    internal fun endpointLabel(value: String): String {
        val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return "некорректный адрес"
        val host = uri.host ?: return "неизвестный узел"
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        return "$host$port$path"
    }

    private fun contentTypeFailure(type: String): String {
        val shown = type.ifBlank { "не указан сервером" }
        return "Неподходящий Content-Type: $shown. Ожидался audio/* или подтверждённая сигнатура аудиофайла."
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

    private fun validateStreamUrl(value: String, allowedHttpHost: String?): String {
        val uri = runCatching { URI(value.trim()) }.getOrNull()
            ?: throw IOException("Некорректный URL аудиопотока.")
        if (uri.host.isNullOrBlank() || uri.userInfo != null) {
            throw IOException("Некорректный URL аудиопотока.")
        }
        if (uri.scheme.equals("https", true)) return uri.toASCIIString()
        if (uri.scheme.equals("http", true) &&
            !allowedHttpHost.isNullOrBlank() &&
            uri.host.equals(allowedHttpHost, ignoreCase = true)
        ) return uri.toASCIIString()
        throw IOException("HTTP разрешён только для проверенных потоков Радио Дача/Радио Ваня; переход на другой HTTP-хост запрещён.")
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
        "User-Agent" to "IvanAI-Radio/1.3",
        "Accept" to "audio/*, application/vnd.apple.mpegurl, application/x-mpegURL, */*",
        "Icy-MetaData" to "0"
    )
    private const val TAG = "IvanRadioPlugin"
    private val GENERIC_BINARY_MIME_TYPES = setOf("", "application/octet-stream", "binary/octet-stream", "application/x-octet-stream")
    private const val AUDIO_SIGNATURE_BYTES = 16
    private const val MAX_RESOLVE_TIME_MS = 15_000L
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_REDIRECTS = 8
    private const val MAX_PLAYLIST_DEPTH = 4
    private const val MAX_PLAYLIST_BYTES = 64 * 1024
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
