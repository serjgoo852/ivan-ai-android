package com.ivan.ai.plugins.radio

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Polls an explicitly configured Icecast/Shoutcast JSON status URL, independent of MediaPlayer. */
internal class JsonStreamMetadataReader(
    private val onMetadata: (RadioTrackMetadata) -> Unit
) {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Radio-JsonMetadata").apply { isDaemon = true }
    }
    private val generation = AtomicLong(0L)
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    @Volatile private var task: Future<*>? = null
    @Volatile private var stopped = true

    @Synchronized fun start(url: String, stationName: String, source: MetadataSource) {
        stop()
        require(source == MetadataSource.ICECAST_JSON || source == MetadataSource.SHOUTCAST_JSON)
        stopped = false
        val runId = generation.incrementAndGet()
        task = executor.submit {
            while (isCurrent(runId) && !Thread.currentThread().isInterrupted) {
                var connection: HttpURLConnection? = null
                try {
                    connection = resolveRadioMetadataRedirect(url)
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val result = StringBuilder()
                        val buffer = CharArray(2048)
                        while (true) {
                            val count = reader.read(buffer)
                            if (count < 0) break
                            if (result.length + count > MAX_RESPONSE_CHARS) {
                                throw IllegalStateException("JSON metadata response exceeds limit")
                            }
                            result.append(buffer, 0, count)
                        }
                        result.toString()
                    }
                    if (isCurrent(runId)) onMetadata(RadioJsonParser.parse(body, stationName, source))
                } catch (error: Exception) {
                    if (isCurrent(runId)) Log.i(TAG, "JSON metadata unavailable: " + (error.message ?: error.javaClass.simpleName))
                } finally {
                    activeConnection.compareAndSet(connection, null)
                    connection?.disconnect()
                }
                if (!isCurrent(runId)) break
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
    }

    /**
     * Resolve each metadata redirect explicitly. HttpURLConnection's automatic redirect
     * handling can silently follow an HTTPS endpoint to an HTTP URL.
     */
    private fun resolveRadioMetadataRedirect(inputUrl: String): HttpURLConnection {
        var current = validateMetadataHttpsUrl(inputUrl)
        var redirects = 0
        while (true) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IvanAI-Radio/1.3")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            activeConnection.set(connection)
            try {
                val code = connection.responseCode
                if (code in REDIRECT_CODES) {
                    if (++redirects > MAX_REDIRECTS) error("Too many JSON metadata redirects")
                    val location = connection.getHeaderField("Location")
                        ?: error("JSON metadata redirect has no Location")
                    val nextUrl = validateMetadataHttpsUrl(URL(URL(current), location).toExternalForm())
                    connection.disconnect()
                    activeConnection.compareAndSet(connection, null)
                    current = nextUrl
                    continue
                }
                if (code != 200) error("JSON metadata expected HTTP 200, got $code")
                return connection
            } catch (error: Throwable) {
                activeConnection.compareAndSet(connection, null)
                connection.disconnect()
                throw error
            }
        }
    }

    private fun validateMetadataHttpsUrl(value: String): String {
        val uri = runCatching { java.net.URI(value.trim()) }.getOrNull()
            ?: error("Invalid JSON metadata URL")
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) {
            error("JSON metadata redirect must remain HTTPS")
        }
        return uri.toASCIIString()
    }

    private fun isCurrent(runId: Long): Boolean = !stopped && generation.get() == runId

    @Synchronized fun stop() {
        stopped = true
        generation.incrementAndGet()
        task?.cancel(true)
        task = null
        activeConnection.getAndSet(null)?.disconnect()
    }

    @Synchronized fun close() {
        stop()
        executor.shutdownNow()
    }

    companion object {
        private const val TAG = "IvanRadioJsonMetadata"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val POLL_INTERVAL_MS = 15_000L
        private const val MAX_RESPONSE_CHARS = 64 * 1024
        private const val MAX_REDIRECTS = 8
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
