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
        val executor = Executors.newFixedThreadPool(minOf(endpoints.size, MAX_PARALLEL_CATALOG_REQUESTS))
        val results = try {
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
        // Do not hide candidates when a preflight request fails: some stations reject probes but play normally.
        return RadioStationStore.deduplicate(candidates.values.toList()).take(safeLimit)
    }

    /**
     * Radio Browser has no city field: its geographic field is state/region.
     * Search the entered spelling, transliteration, and the known region so a city
     * query can still find stations registered under Primorsky Krai.
     */
    internal fun searchTerms(query: String): List<String> {
        val normalized = query.trim()
        val cityAliases = mapOf(
            "владивосток" to listOf("Vladivostok", "Приморский край", "Primorsky Krai"),
            "vladivostok" to listOf("Владивосток", "Приморский край", "Primorsky Krai"),
            "находка" to listOf("Nakhodka", "Приморский край", "Primorsky Krai"),
            "nakhodka" to listOf("Находка", "Приморский край", "Primorsky Krai"),
            "партизанск" to listOf("Partizansk", "Приморский край", "Primorsky Krai"),
            "partizansk" to listOf("Партизанск", "Приморский край", "Primorsky Krai"),
            "уссурийск" to listOf("Ussuriysk", "Приморский край", "Primorsky Krai"),
            "ussuriysk" to listOf("Уссурийск", "Приморский край", "Primorsky Krai")
        )
        val aliases = cityAliases.entries.firstOrNull { normalized.contains(it.key, ignoreCase = true) }?.value.orEmpty()
        return (listOf(normalized) + aliases).distinct()
    }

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
                RadioStation("catalog_" + stream.hashCode().toUInt().toString(16), name, stream, genre, true)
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
}
