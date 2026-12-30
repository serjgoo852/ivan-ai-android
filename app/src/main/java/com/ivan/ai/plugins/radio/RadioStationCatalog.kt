package com.ivan.ai.plugins.radio

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object RadioStationCatalog {
    fun search(query: String, limit: Int = 12): List<RadioStation> {
        require(query.isNotBlank()) { "Укажи название станции или жанр." }
        val safeLimit = limit.coerceIn(1, 25)
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        // Keep the existing de1 mirror as a fallback while adding the all.api discovery routes.
        val allApi = "https://all.api.radio-browser.info/json/stations/search"
        val de1Api = "https://de1.api.radio-browser.info/json/stations/search"
        // Do not let the directory's broken flag hide stations from discovery.
        // Availability is a separate, explicit check and must not control search results.
        val suffix = "&limit=40&order=clickcount&reverse=true"
        val endpoints = listOf(
            "$allApi?countrycode=RU&name=$encoded$suffix",
            "$allApi?name=$encoded$suffix",
            "$allApi?state=$encoded$suffix",
            "$allApi?tag=$encoded$suffix",
            "$de1Api?name=$encoded$suffix",
            "$de1Api?tag=$encoded$suffix"
        )
        val candidates = linkedMapOf<String, RadioStation>()
        val failures = mutableListOf<Throwable>()
        endpoints.forEach { endpoint ->
            // A temporary failure of the name endpoint must not suppress genre results (or vice versa).
            runCatching { fetchStations(endpoint) }
                .onSuccess { stations -> stations.forEach { station -> candidates.putIfAbsent(station.streamUrl, station) } }
                .onFailure { failures += it }
        }
        if (candidates.isEmpty() && failures.size == endpoints.size) {
            val reason = failures.firstOrNull()?.localizedMessage ?: "нет соединения"
            throw IllegalStateException("Не удалось связаться с каталогом радиостанций: $reason", failures.firstOrNull())
        }

        // Search is discovery only: return catalog matches even when a station is currently
        // unreachable. Call checkStream() separately when the user explicitly requests a test
        // or when playback starts; a temporary outage must not erase a station from search.
        return RadioStationStore.deduplicate(candidates.values.toList()).take(safeLimit)
    }

    private fun fetchStations(endpoint: String): List<RadioStation> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IvanAI-Radio/1.4")
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(connection.responseCode in 200..299) { "Каталог вернул HTTP ${connection.responseCode}" }
            val json = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            return (0 until json.length()).mapNotNull { i ->
                val item = json.optJSONObject(i) ?: return@mapNotNull null
                val stream = item.optString("url_resolved").ifBlank { item.optString("url") }.trim()
                val name = item.optString("name").trim()
                if (name.isBlank() || !RadioStation.isValidStreamUrl(stream)) return@mapNotNull null
                RadioStation(
                    "catalog_" + stream.hashCode().toUInt().toString(16),
                    name,
                    stream,
                    item.optString("tags").split(",").map { it.trim() }.filter { it.isNotBlank() }
                        .joinToString(", ").ifBlank { "Радио из каталога" },
                    true
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Uses the same playback URL validation, redirect and playlist resolver. This verifies that
     * the endpoint exposes a supported audio source; actual audio output is confirmed only
     * when MediaPlayer prepares and starts the station.
     */
    fun checkStream(streamUrl: String): String? {
        if (!RadioStation.isValidStreamUrl(streamUrl)) return "Нужна корректная HTTPS-ссылка или разрешённый HTTP-хост радиостанции"
        return runCatching { RadioStreamResolver.resolve(streamUrl) }
            .fold(
                onSuccess = { null },
                onFailure = { error ->
                    when (error) {
                        is SocketTimeoutException -> "Таймаут проверки: сервер не ответил вовремя"
                        else -> error.localizedMessage ?: "Поток недоступен: ${error.javaClass.simpleName}"
                    }
                }
            )
    }

    fun isStreamReachable(streamUrl: String): Boolean = checkStream(streamUrl) == null

    private const val MAX_STREAM_CHECKS = 12
    private const val MAX_PARALLEL_STREAM_CHECKS = 12
    private const val STREAM_CHECK_BATCH_TIMEOUT_MS = 10_000L
}
