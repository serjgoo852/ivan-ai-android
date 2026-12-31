package com.ivan.ai.plugins.radio

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.Locale

object RadioStationCatalog {
    private val synonymGroups = listOf(
        listOf("поп", "попса", "pop", "pop music", "dance pop", "russian pop", "эстрада"),
        listOf("новогоднее", "новогодний", "новый год", "нг", "christmas", "new year", "xmas",
            "holiday", "winter"),
        listOf("русская", "русские", "русское", "русский", "russian", "russia")
    )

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

        // Probe a small batch concurrently: serial 9-second checks could leave the UI waiting
        // several minutes when a directory returns dead stations.
        val uniqueCandidates = RadioStationStore.deduplicate(candidates.values.toList())
            .take(MAX_STREAM_CHECKS)
        if (uniqueCandidates.isEmpty()) return emptyList()
        val executor = Executors.newFixedThreadPool(MAX_PARALLEL_STREAM_CHECKS)
        val available = try {
            val tasks = uniqueCandidates.map { station ->
                Callable { station to checkStream(station.streamUrl) }
            }
            executor.invokeAll(tasks, STREAM_CHECK_BATCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .mapNotNull { future ->
                    if (future.isCancelled) return@mapNotNull null
                    runCatching { future.get() }.getOrNull()
                }
                .filter { (_, failure) -> failure == null }
                .map { (station, _) -> station }
                .take(safeLimit)
        } finally {
            executor.shutdownNow()
        }
        return RadioStationStore.deduplicate(available)
    }

    /**
     * Match every query token against any available station field, independent of order.
     * Hashtags are token separators; punctuation and repeated whitespace are normalized.
     */
    fun matchesSearchQuery(
        name: String,
        tags: String,
        query: String,
        additionalFields: List<String> = emptyList()
    ): Boolean {
        val queryGroups = searchTokenAlternatives(query)
        if (queryGroups.isEmpty()) return false
        val stationTokens = (listOf(name, tags) + additionalFields)
            .flatMap(::normalizedSearchTokens)
            .toSet()
        return queryGroups.all { alternatives ->
            alternatives.any { stationTokens.containsAll(it) }
        }
    }

    private fun searchTokenAlternatives(query: String): List<List<List<String>>> =
        normalizedSearchTokens(query).map { token ->
            val synonyms = synonymGroups.firstOrNull { group ->
                group.any { alias -> token in normalizedSearchTokens(alias) }
            }
            val alternatives = linkedSetOf<List<String>>()
            alternatives += listOf(token)
            synonyms.orEmpty().forEach { alias ->
                normalizedSearchTokens(alias).takeIf { it.isNotEmpty() }?.let(alternatives::add)
            }
            alternatives.toList()
        }

    private fun normalizedSearchTokens(value: String): List<String> =
        value.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }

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
                val searchMetadata = listOf(
                    "description", "category", "group", "country", "countrycode", "language",
                    "source", "homepage", "favicon", "tags", "url", "url_resolved"
                ).map { item.optString(it).trim() }
                    .filter { it.isNotBlank() && !it.equals("null", true) }
                    .joinToString(" ")
                RadioStation(
                    "catalog_" + stream.hashCode().toUInt().toString(16),
                    name,
                    stream,
                    item.optString("tags").split(",").map { it.trim() }.filter { it.isNotBlank() }
                        .joinToString(", ").ifBlank { "Радио из каталога" },
                    true,
                    searchMetadata = searchMetadata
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

    private const val MAX_STREAM_CHECKS = 12
    private const val MAX_PARALLEL_STREAM_CHECKS = 12
    private const val STREAM_CHECK_BATCH_TIMEOUT_MS = 10_000L
}
