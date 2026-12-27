package com.ivan.ai.plugins.radio

import android.util.Log
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference

/** Independent ICY metadata connection; it never owns or changes MediaPlayer. */
internal class IcyStreamMetadataReader(private val onMetadata: (RadioTrackMetadata) -> Unit) {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "Ivan-Radio-Metadata").apply { isDaemon = true } }
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    @Volatile private var task: Future<*>? = null
    @Volatile private var stopped = true

    @Synchronized fun start(url: String, stationName: String, requestHeaders: Map<String, String>) {
        stop()
        stopped = false
        task = executor.submit {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 8_000; readTimeout = 8_000; instanceFollowRedirects = true
                    requestHeaders.forEach { (key, value) -> if (!key.equals("Icy-MetaData", true)) setRequestProperty(key, value) }
                    setRequestProperty("Icy-MetaData", "1")
                }
                activeConnection.set(connection)
                connection.connect()
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("ICY metadata HTTP $code")
                val interval = connection.getHeaderField("icy-metaint")?.toIntOrNull()
                    ?: throw IllegalStateException("Станция не передаёт ICY StreamTitle")
                require(interval > 0) { "Некорректный icy-metaint" }
                BufferedInputStream(connection.inputStream).use { input ->
                    val audio = ByteArray(8192)
                    while (!stopped && !Thread.currentThread().isInterrupted) {
                        var remaining = interval
                        while (remaining > 0 && !stopped) {
                            val count = input.read(audio, 0, minOf(audio.size, remaining))
                            if (count < 0) return@submit
                            remaining -= count
                        }
                        if (stopped) break
                        val lengthByte = input.read()
                        if (lengthByte < 0) break
                        val size = lengthByte * 16
                        if (size == 0) { onMetadata(RadioTrackParser.parse(stationName, null)); continue }
                        val bytes = ByteArray(size)
                        var offset = 0
                        while (offset < size && !stopped) {
                            val count = input.read(bytes, offset, size - offset)
                            if (count < 0) break
                            offset += count
                        }
                        if (offset == size) {
                            val block = String(bytes, Charsets.ISO_8859_1)
                            val title = STREAM_TITLE.find(block)?.groupValues?.getOrNull(1)?.replace("\\'", "'")?.replace("\\\\", "\\")?.trim()
                            onMetadata(RadioTrackParser.parse(stationName, title))
                        }
                    }
                }
            } catch (error: Exception) {
                if (!stopped) Log.i(TAG, "ICY metadata unavailable: " + (error.message ?: error.javaClass.simpleName))
            } finally {
                activeConnection.compareAndSet(connection, null)
                connection?.disconnect()
            }
        }
    }

    @Synchronized fun stop() {
        stopped = true
        task?.cancel(true)
        task = null
        activeConnection.getAndSet(null)?.disconnect()
    }

    companion object {
        private const val TAG = "IvanRadioMetadata"
        private val STREAM_TITLE = Regex("""StreamTitle='(.*?)';""", RegexOption.IGNORE_CASE)
    }
}
