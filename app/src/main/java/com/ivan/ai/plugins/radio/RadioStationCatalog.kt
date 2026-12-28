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
        require(query.isNotBlank()) { "Укажи название станции, регион или жанр." }
        val safeLimit = limit.coerceIn(1, 25)
        val normalized = query.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
        val primorskyCityTerms = primorskyKraiCityTerms(normalized)
        val endpoints = if (primorskyCityTerms.isNotEmpty()) {
            // Radio Browser currently has no Primorsky Krai state records. Search verified
            // station-name metadata within Russia instead of relying on an empty state field.
            primorskyCityTerms.map { city ->
                val encoded = URLEncoder.encode(city, "UTF-8")
                "https://all.api.radio-browser.info/json/stations/search?countrycode=RU&name=$encoded&limit=100&hidebroken=true&order=clickcount&reverse=true"
            }
        } else {
            searchTerms(query).flatMap { term ->
                val encoded = URLEncoder.encode(term, "UTF-8")
                listOf(
                    "https://all.api.radio-browser.info/json/stations/search?state=$encoded&limit=100&hidebroken=true&order=clickcount&reverse=true",
                    "https://all.api.radio-browser.info/json/stations/search?name=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true",
                    "https://all.api.radio-browser.info/json/stations/search?tag=$encoded&limit=40&hidebroken=true&order=clickcount&reverse=true"
                )
            }
        }.distinct()
        val executor = Executors.newFixedThreadPool(minOf(endpoints.size + 1, MAX_PARALLEL_CATALOG_REQUESTS))
        val results = try {
            // Requests are field-specific: state for catalog regions, name for verified city fallback.
            val tasks = endpoints.map { endpoint -> Callable { fetchStations(endpoint) } }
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

    /** Verified station-name fallback for regions missing from Radio Browser state metadata. */
    internal fun primorskyKraiCityTerms(normalizedQuery: String): List<String> {
        return when (normalizedQuery) {
            "приморский край", "приморье", "primorsky krai", "primorye",
            "primorsky territory", "primorsky region" -> listOf("Владивосток")
            else -> emptyList()
        }
    }

    /** Expand known region names to metadata terms supported by the live catalog. */
    internal fun searchTerms(query: String): List<String> {
        val normalized = query.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
        val aliases = when (normalized) {
            "приморский край", "приморье", "primorsky krai", "primorye",
            "primorsky territory", "primorsky region" -> listOf("Владивосток")
            "кемеровская область", "кемеровская область — кузбасс", "кемеровская область-кузбасс", "кузбасс" ->
                listOf("Kemerovskaja oblast'", "Kemerovo Oblast", "Kemerovo Region", "Kuzbass")
            else -> emptyList()
        }
        return (listOf(query.trim()) + aliases).filter { it.isNotBlank() }.distinct()
    }


    private fun fetchStations(endpoint: String): List<RadioStation> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 7_000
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
                if (name.isBlank() || !RadioStation.isValidPlaybackUrl(name, stream)) return@mapNotNull null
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
     * Uses the same verified redirect and playlist resolver as playback. This verifies that
     * the endpoint exposes a supported audio source; actual audio output is confirmed only
     * when MediaPlayer prepares and starts the station.
     */
    fun checkStream(streamUrl: String, stationName: String? = null): String? {
        if (!RadioStation.isValidPlaybackUrl(stationName.orEmpty(), streamUrl)) return "Нужна корректная HTTPS-ссылка или проверенный поток Радио Дача/Радио Ваня"
        return runCatching { RadioStreamResolver.resolve(streamUrl, stationName) }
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
}
