package com.ivan.ai.plugins.radio

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object RadioStationCatalog {
    private const val RESULT_LIMIT = 50
    private const val PER_REQUEST_LIMIT = 40
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val SEARCH_DEADLINE_MS = 12_000L

    private data class SearchQuery(
        val field: String,
        val value: String,
        val countryCode: String? = null,
        val language: String? = null
    )

    private val synonymGroups = listOf(
        listOf("поп", "попса", "pop", "pop music", "dance pop", "russian pop", "эстрада"),
        listOf("новогоднее", "новогодний", "новый год", "нг", "christmas", "new year", "xmas",
            "holiday", "winter"),
        listOf("русские", "русское", "русский", "russian", "russia")
    )

    fun search(query: String, limit: Int = RESULT_LIMIT): List<RadioStation> {
        require(query.isNotBlank()) { "Укажи название станции или жанр." }
        val safeLimit = limit.coerceIn(1, 60)
        val normalized = query.trim().lowercase(Locale.ROOT)
        val textQuery = stripHashtags(normalized)
        val russianIntent = containsAny(normalized, synonymGroups[2])
        val terms = searchTerms(normalized)

        val queries = linkedSetOf<SearchQuery>()
        terms.forEach { term ->
            queries += SearchQuery("name", term)
            queries += SearchQuery("tag", term)
            if (russianIntent) {
                queries += SearchQuery("tag", term, countryCode = "RU")
                queries += SearchQuery("tag", term, language = "russian")
            }
        }
        if (russianIntent) {
            queries += SearchQuery("name", textQuery.ifBlank { "russian" }, countryCode = "RU")
            queries += SearchQuery("tag", "russian", countryCode = "RU")
            queries += SearchQuery("tag", "русский", countryCode = "RU")
            queries += SearchQuery("name", "russian", language = "russian")
        }
        if (queries.isEmpty()) queries += SearchQuery("tag", normalized.removePrefix("#"))

        val hosts = listOf(
            "https://all.api.radio-browser.info",
            "https://de1.api.radio-browser.info"
        )
        val endpoints = queries.flatMap { q ->
            hosts.map { host -> buildEndpoint(host, q) }
        }.distinct()

        val executor = Executors.newFixedThreadPool(minOf(8, endpoints.size.coerceAtLeast(1)))
        val candidates = linkedMapOf<String, RadioStation>()
        val failures = mutableListOf<Throwable>()
        val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()
        val cancellationRequested = AtomicBoolean(false)
        try {
            val tasks = endpoints.map { endpoint ->
                Callable { fetchStations(endpoint, activeConnections, cancellationRequested) }
            }
            val futures = executor.invokeAll(tasks, SEARCH_DEADLINE_MS, TimeUnit.MILLISECONDS)
            if (futures.any { it.isCancelled }) {
                // The shared 12-second deadline expired: abort outstanding socket reads now.
                disconnectActiveConnections(activeConnections, cancellationRequested)
            }
            futures.forEach { future ->
                if (future.isCancelled) return@forEach
                runCatching { future.get() }
                    .onSuccess { stations ->
                        stations.forEach { station ->
                            candidates.putIfAbsent(RadioStationStore.normalizeUrl(station.streamUrl), station)
                        }
                    }
                    .onFailure { failures += it }
            }
        } finally {
            // invokeAll cancels unfinished futures at the deadline. Disconnect their sockets
            // explicitly as interruption alone does not reliably abort HttpURLConnection reads.
            disconnectActiveConnections(activeConnections, cancellationRequested)
            executor.shutdownNow()
            runCatching { executor.awaitTermination(1, TimeUnit.SECONDS) }
        }

        if (candidates.isEmpty() && failures.size == endpoints.size) {
            val reason = failures.firstOrNull()?.localizedMessage ?: "нет соединения"
            throw IllegalStateException("Не удалось связаться с каталогом радиостанций: $reason", failures.firstOrNull())
        }
        return RadioStationStore.deduplicate(candidates.values.toList()).take(safeLimit)
    }

    /**
     * Shared query expansion for remote catalog search and the dialog's local result filter.
     * Hashtags are treated as search terms, not as literal characters in station metadata.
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

        // Every query token must match, but tokens may occur in any order and in
        // different station fields. Synonym phrases remain alternatives for one token.
        return queryGroups.all { alternatives ->
            alternatives.any { stationTokens.containsAll(it) }
        }
    }

    private fun searchTokenAlternatives(query: String): List<List<List<String>>> {
        val queryTokens = normalizedSearchTokens(query)
        return queryTokens.map { token ->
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
    }

    private fun normalizedSearchTokens(value: String): List<String> =
        value.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }

    private fun searchTerms(query: String): List<String> {
        val normalized = query.trim().lowercase(Locale.ROOT)
        if (normalized.isBlank()) return emptyList()
        val hashtags = Regex("#([\\p{L}\\p{N}_-]+)").findAll(normalized)
            .map { it.groupValues[1] }.distinct().toList()
        val textQuery = stripHashtags(normalized)
        val terms = linkedSetOf<String>()
        if (textQuery.isNotBlank()) terms += expandSynonyms(textQuery)
        terms += hashtags.flatMap(::expandSynonyms)
        return terms.toList()
    }

    private fun stripHashtags(value: String): String =
        value.replace(Regex("#[\\p{L}\\p{N}_-]+"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun expandSynonyms(value: String): List<String> {
        val normalized = value.trim().lowercase(Locale.ROOT)
        val group = synonymGroups.firstOrNull { aliases ->
            aliases.any { alias -> normalized == alias || normalized.split(' ').contains(alias) }
        }
        return (listOf(normalized) + group.orEmpty()).distinct()
    }

    private fun containsAny(value: String, terms: List<String>): Boolean =
        terms.any { term -> value == term || value.contains(term) }

    private fun buildEndpoint(host: String, query: SearchQuery): String {
        val params = mutableListOf(
            "${query.field}=${URLEncoder.encode(query.value, "UTF-8")}",
            "limit=$PER_REQUEST_LIMIT",
            "order=clickcount",
            "reverse=true"
        )
        query.countryCode?.let { params += "countrycode=$it" }
        query.language?.let { params += "language=${URLEncoder.encode(it, "UTF-8")}" }
        return "$host/json/stations/search?${params.joinToString("&")}"
    }

    private fun disconnectActiveConnections(
        activeConnections: MutableSet<HttpURLConnection>,
        cancellationRequested: AtomicBoolean
    ) {
        cancellationRequested.set(true)
        activeConnections.toList().forEach { connection ->
            runCatching { connection.disconnect() }
        }
    }

    private fun fetchStations(
        endpoint: String,
        activeConnections: MutableSet<HttpURLConnection>,
        cancellationRequested: AtomicBoolean
    ): List<RadioStation> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IvanAI-Radio/1.4")
            setRequestProperty("Accept", "application/json")
        }
        activeConnections.add(connection)
        if (cancellationRequested.get()) {
            activeConnections.remove(connection)
            connection.disconnect()
            throw InterruptedException("Поиск радиостанций отменён")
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
            activeConnections.remove(connection)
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
}
