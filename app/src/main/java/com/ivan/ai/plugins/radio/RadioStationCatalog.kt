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
        require(query.isNotBlank()) { "Укажи название станции, город или жанр." }
        val safeLimit = limit.coerceIn(1, 25)
        val terms = searchTerms(query)
        val endpoints = terms.flatMap { term ->
            val encoded = URLEncoder.encode(term, "UTF-8")
            listOf(
                "https://all.api.radio-browser.info/json/stations/search?name=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true",
                "https://all.api.radio-browser.info/json/stations/search?tag=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true",
                "https://all.api.radio-browser.info/json/stations/search?state=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true"
            )
        }.distinct()
        val executor = Executors.newFixedThreadPool(minOf(endpoints.size + 1, MAX_PARALLEL_CATALOG_REQUESTS))
        val results = try {
            val tasks = endpoints.map { endpoint -> Callable { fetchStations(endpoint) } }.toMutableList()
            // City lookup is language-independent and works for any city, not a hard-coded list.
            tasks += Callable { searchStationsNearCity(query) }
            executor.invokeAll(tasks, CATALOG_BATCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .filterNot { it.isCancelled }
                .mapNotNull { future -> runCatching { future.get() }.getOrNull() }
        } finally {
            executor.shutdownNow()
        }
        val candidates = linkedMapOf<String, RadioStation>()
        results.flatten().forEach { station -> candidates.putIfAbsent(station.streamUrl, station) }
        if (candidates.isEmpty() && results.isEmpty()) {
            throw IllegalStateException("Каталог радиостанций не ответил за ${CATALOG_BATCH_TIMEOUT_MS / 1000} сек.")
        }
        return RadioStationStore.deduplicate(candidates.values.toList()).take(safeLimit)
    }

    /**
     * Resolve an arbitrary city name to coordinates, then use Radio Browser's
     * geographic radius search. Open-Meteo geocoding is free and requires no API key.
     * Text searches still run in parallel as a fallback for stations without coordinates.
     */
    private fun searchStationsNearCity(city: String): List<RadioStation> {
        val encoded = URLEncoder.encode(city.trim(), "UTF-8")
        val geocodeUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
        val geocodeConnection = (URL(geocodeUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 5_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IvanAI-Radio/1.3")
            setRequestProperty("Accept", "application/json")
        }
        val location = try {
            check(geocodeConnection.responseCode in 200..299) { "Геокодер недоступен" }
            val root = org.json.JSONObject(geocodeConnection.inputStream.bufferedReader().use { it.readText() })
            val first = root.optJSONArray("results")?.optJSONObject(0) ?: return emptyList()
            val latitude = first.optDouble("latitude", Double.NaN)
            val longitude = first.optDouble("longitude", Double.NaN)
            if (!latitude.isFinite() || !longitude.isFinite()) return emptyList()
            latitude to longitude
        } finally {
            geocodeConnection.disconnect()
        }
        val (latitude, longitude) = location
        val endpoint = "https://all.api.radio-browser.info/json/stations/search?has_geo_info=true&geo_lat=$latitude&geo_long=$longitude&geo_distance=$CITY_SEARCH_RADIUS_METERS&limit=100&hidebroken=true&order=clickcount&reverse=true"
        return fetchStations(endpoint)
    }

    /** Keep the user's query intact; city matching is handled by geocoding, not a fixed alias table. */
    internal fun searchTerms(query: String): List<String> = listOf(query.trim()).filter { it.isNotBlank() }


    private fun fetchStations(endpoint: String): List<RadioStation> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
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
                val tags = item.optString("tags").split(",").map { it.trim() }.filter { it.isNotBlank() }
                val region = item.optString("state").trim()
                val country = item.optString("country").trim()
                val genre = (tags + listOf(region, country).filter { it.isNotBlank() }).distinct().joinToString(", ").ifBlank { "Радио из каталога" }
                RadioStation("catalog_" + stream.hashCode().toUInt().toString(16), name, stream, genre, true, imageUrl = item.optString("favicon").takeIf { RadioStation.isValidStreamUrl(it) })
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

    private const val MAX_PARALLEL_CATALOG_REQUESTS = 6
    private const val CATALOG_BATCH_TIMEOUT_MS = 15_000L
    private const val CITY_SEARCH_RADIUS_METERS = 50_000
}
