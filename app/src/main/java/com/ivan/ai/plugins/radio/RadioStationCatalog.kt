package com.ivan.ai.plugins.radio

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL

object RadioStationCatalog {
    fun search(query: String, limit: Int = 12): List<RadioStation> {
        require(query.isNotBlank()) { "Укажи название станции или жанр." }
        val safeLimit = limit.coerceIn(1, 25)
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        // Search both station names and tags: the latter makes genre queries useful.
        val endpoints = listOf(
            "https://de1.api.radio-browser.info/json/stations/search?name=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true",
            "https://de1.api.radio-browser.info/json/stations/search?tag=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true"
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

        // Bound network probes: a catalogue can return many dead streams and each probe has a timeout.
        val available = mutableListOf<RadioStation>()
        val uniqueCandidates = RadioStationStore.deduplicate(candidates.values.toList())
        for (station in uniqueCandidates.take(MAX_STREAM_CHECKS)) {
            if (checkStream(station.streamUrl) == null) {
                available += station
                if (available.size >= safeLimit) break
            }
        }
        return RadioStationStore.deduplicate(available)
    }

    private fun fetchStations(endpoint: String): List<RadioStation> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IvanAI-Radio/1.2")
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
     * Uses the same HTTPS redirect and playlist resolver as playback. This verifies that
     * the endpoint exposes a supported audio source; actual audio output is confirmed only
     * when MediaPlayer prepares and starts the station.
     */
    fun checkStream(streamUrl: String): String? {
        if (!RadioStation.isValidStreamUrl(streamUrl)) return "Нужна корректная HTTPS-ссылка на поток"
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

    private const val MAX_STREAM_CHECKS = 30
}
