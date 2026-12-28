package com.ivan.ai.plugins.radio

import android.util.Log
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/** Independent ICY metadata connection; it never owns or changes MediaPlayer. */
internal class IcyStreamMetadataReader(private val onMetadata: (RadioTrackMetadata) -> Unit) {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "Ivan-Radio-Metadata").apply { isDaemon = true } }
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    @Volatile private var task: Future<*>? = null
    @Volatile private var stopped = true
    private val generation = AtomicLong(0L)

    @Synchronized fun start(url: String, stationName: String, requestHeaders: Map<String, String>) {
        stop()
        stopped = false
        val runId = generation.incrementAndGet()
        task = executor.submit {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 8_000; readTimeout = 8_000; instanceFollowRedirects = true
                    requestHeaders.forEach { (key, value) -> if (!key.equals("Icy-MetaData", true)) setRequestProperty(key, value) }
                    setRequestProperty("Icy-MetaData", "1")
                }
                activeConnection.set(connection)
                if (!isCurrent(runId)) { connection.disconnect(); return@submit }
                connection.connect()
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("ICY metadata HTTP $code")
                val rawInterval = connection.getHeaderField("icy-metaint")
                val interval = rawInterval?.toIntOrNull()
                if (interval == null || interval <= 0) {
                    if (isCurrent(runId)) {
                        val reason = if (rawInterval == null) {
                            "Станция не передаёт название композиции (нет icy-metaint); доступно только название станции и эфир."
                        } else {
                            "Станция передала некорректный icy-metaint; название композиции недоступно."
                        }
                        onMetadata(RadioTrackMetadata(stationName, source = MetadataSource.NONE, status = reason))
                    }
                    return@submit
                }
                BufferedInputStream(connection.inputStream).use { input ->
                    val audio = ByteArray(8192)
                    while (isCurrent(runId) && !Thread.currentThread().isInterrupted) {
                        var remaining = interval
                        while (remaining > 0 && isCurrent(runId)) {
                            val count = input.read(audio, 0, minOf(audio.size, remaining))
                            if (count < 0) return@submit
                            remaining -= count
                        }
                        if (!isCurrent(runId)) break
                        val lengthByte = input.read()
                        if (lengthByte < 0) break
                        val size = lengthByte * 16
                        if (size == 0) continue
                        val bytes = ByteArray(size)
                        var offset = 0
                        while (offset < size && isCurrent(runId)) {
                            val count = input.read(bytes, offset, size - offset)
                            if (count < 0) break
                            offset += count
                        }
                        if (offset == size) {
                            if (isCurrent(runId)) onMetadata(RadioTrackParser.parseIcyBytes(stationName, bytes))
                        }
                    }
                }
            } catch (error: Exception) {
                if (isCurrent(runId)) Log.i(TAG, "ICY metadata unavailable: " + (error.message ?: error.javaClass.simpleName))
            } finally {
                activeConnection.compareAndSet(connection, null)
                connection?.disconnect()
            }
        }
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
        private const val TAG = "IvanRadioMetadata"
    }
}
