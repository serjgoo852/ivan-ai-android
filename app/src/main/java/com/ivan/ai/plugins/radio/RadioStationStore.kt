package com.ivan.ai.plugins.radio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Station lists come from imported JSON packs and user-added entries, not hardcoded APK presets. */
class RadioStationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun all(): List<RadioStation> = deduplicate(readStations(KEY_IMPORTED) + readStations(KEY_CUSTOM))

    fun currentIndex(): Int = prefs.getInt(KEY_CURRENT_INDEX, 0).coerceIn(0, (all().size - 1).coerceAtLeast(0))

    /** Favorite station identities are stored separately and survive catalog imports/updates. */
    fun favorites(): List<RadioStation> {
        val keys = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()
        return all().filter { favoriteKey(it) in keys }
    }

    fun isFavorite(station: RadioStation): Boolean =
        favoriteKey(station) in prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty()

    fun toggleFavorite(station: RadioStation): Boolean {
        val keys = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toMutableSet()
        val key = favoriteKey(station)
        val nowFavorite = if (key in keys) { keys.remove(key); false } else { keys.add(key); true }
        prefs.edit().putStringSet(KEY_FAVORITES, keys).apply()
        return nowFavorite
    }

    private fun favoriteKey(station: RadioStation): String =
        normalizeUrl(station.streamUrl).ifBlank { normalizeName(station.name) }

    fun setCurrentIndex(index: Int) {
        prefs.edit().putInt(KEY_CURRENT_INDEX, index.coerceIn(0, (all().size - 1).coerceAtLeast(0))).apply()
    }

    fun add(name: String, url: String, genre: String = "Моя станция"): RadioStation {
        require(name.isNotBlank()) { "Укажи название станции." }
        require(RadioStation.isValidStreamUrl(url)) { "Нужна корректная HTTPS-ссылка на аудиопоток." }
        val station = RadioStation(
            "user_" + url.trim().hashCode().toUInt().toString(16),
            name.trim(), url.trim(), genre.trim().ifBlank { "Моя станция" }, true
        )
        val current = readStations(KEY_CUSTOM).filterNot { sameStation(it, station) }
        writeStations(KEY_CUSTOM, current + station)
        return station
    }

    /** Permanently removes a station from both imported and user-added lists. */
    fun remove(station: RadioStation): Boolean {
        val imported = readStations(KEY_IMPORTED)
        val custom = readStations(KEY_CUSTOM)
        val nextImported = imported.filterNot { sameStation(it, station) }
        val nextCustom = custom.filterNot { sameStation(it, station) }
        val removed = nextImported.size != imported.size || nextCustom.size != custom.size
        if (removed) {
            writeStations(KEY_IMPORTED, nextImported)
            writeStations(KEY_CUSTOM, nextCustom)
            val remaining = nextImported.size + nextCustom.size
            prefs.edit().putInt(KEY_CURRENT_INDEX, prefs.getInt(KEY_CURRENT_INDEX, 0)
                .coerceIn(0, (remaining - 1).coerceAtLeast(0))).apply()
        }
        return removed
    }

    /** Imports a raw Radio Browser API station array without discarding existing stations or selection. */
    fun importRadioBrowserJson(jsonText: String): Int {
        val parsed = parseRadioBrowserJson(jsonText)
        val previousIndex = currentIndex()
        val previouslySelected = all().getOrNull(previousIndex)

        val mergedImported = deduplicate(parsed + readStations(KEY_IMPORTED))
        writeStations(KEY_IMPORTED, mergedImported)

        val mergedAll = deduplicate(mergedImported + readStations(KEY_CUSTOM))
        val selectedIndex = previouslySelected?.let { selected ->
            mergedAll.indexOfFirst { sameStation(it, selected) }
        } ?: -1
        val nextIndex = if (selectedIndex >= 0) selectedIndex
            else previousIndex.coerceIn(0, (mergedAll.size - 1).coerceAtLeast(0))
        prefs.edit().putInt(KEY_CURRENT_INDEX, nextIndex).apply()
        return parsed.size
    }

    /** Import format=ivan-radio-stations, version=1. Merges presets while preserving custom stations and selection. */
    fun importJson(jsonText: String): Int {
        val parsed = parseJson(jsonText)
        val previousIndex = currentIndex()
        val previouslySelected = all().getOrNull(previousIndex)

        // New pack entries take precedence on a match, while stations absent from
        // the new pack remain available. Custom stations and favorites are separate.
        val mergedImported = deduplicate(parsed + readStations(KEY_IMPORTED))
        writeStations(KEY_IMPORTED, mergedImported)

        val mergedAll = deduplicate(mergedImported + readStations(KEY_CUSTOM))
        val selectedIndex = previouslySelected?.let { selected ->
            mergedAll.indexOfFirst { sameStation(it, selected) }
        } ?: -1
        val nextIndex = if (selectedIndex >= 0) selectedIndex
            else previousIndex.coerceIn(0, (mergedAll.size - 1).coerceAtLeast(0))
        prefs.edit().putInt(KEY_CURRENT_INDEX, nextIndex).apply()
        return parsed.size
    }

    private fun readStations(key: String): List<RadioStation> = runCatching {
        val array = JSONArray(prefs.getString(key, "[]"))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            runCatching {
                RadioStation(
                    item.getString("id"), item.getString("name"), item.getString("url"),
                    item.optString("genre", "Моя станция"), true,
                    item.optString("metadata_url").takeIf { it.isNotBlank() && it != "null" },
                    runCatching { MetadataSource.valueOf(item.optString("metadata_source", "ICECAST_JSON")) }.getOrDefault(MetadataSource.ICECAST_JSON)
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    private fun writeStations(key: String, stations: List<RadioStation>) {
        val array = JSONArray()
        stations.forEach { station ->
            array.put(JSONObject().put("id", station.id).put("name", station.name)
                .put("url", station.streamUrl).put("genre", station.genre)
                .put("metadata_url", station.metadataUrl).put("metadata_source", station.metadataSource.name))
        }
        prefs.edit().putString(key, array.toString()).apply()
    }

    companion object {
        fun parseRadioBrowserJson(jsonText: String): List<RadioStation> {
            require(jsonText.toByteArray(Charsets.UTF_8).size <= 2 * 1024 * 1024) {
                "Ответ каталога слишком большой (максимум 2 МиБ)."
            }
            val trimmed = jsonText.trimStart('\uFEFF', '\u0000', ' ', '\t', '\r', '\n').trimEnd()
            val array = JSONArray(trimmed)
            val parsed = mutableListOf<RadioStation>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name").trim()
                val url = sequenceOf("url_resolved", "url")
                    .map { item.optString(it).trim() }
                    .firstOrNull { RadioStation.isValidStreamUrl(it) }
                    .orEmpty()
                if (name.isBlank() || url.isBlank()) continue
                val tags = item.optString("tags").split(",")
                    .map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
                val country = item.optString("country").trim()
                val genre = listOf(tags, country).filter { it.isNotBlank() }
                    .joinToString(" · ").ifBlank { "Радио из Radio Browser" }
                val id = item.optString("stationuuid").trim()
                    .ifBlank { "radio_browser_" + url.hashCode().toUInt().toString(16) }
                val station = RadioStation(id, name, url, genre, false)
                if (parsed.none { sameStation(it, station) }) parsed += station
                if (parsed.size >= MAX_IMPORTED_STATIONS) break
            }
            require(parsed.isNotEmpty()) {
                "Каталог ответил, но в списке нет станций с поддерживаемыми HTTPS-потоками."
            }
            return parsed
        }

        fun parseJson(jsonText: String): List<RadioStation> {
            require(jsonText.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) {
                "JSON-пакет слишком большой (максимум 512 КБ)."
            }
            // Strip a UTF-8 BOM even when a provider prepends whitespace.
            val trimmed = jsonText.trimStart('\uFEFF', '\u0000', ' ', '\t', '\r', '\n').trimEnd()
            val array = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    val pack = root.optJSONObject("pack")
                    root.optJSONArray("stations") ?: root.optJSONArray("items") ?: pack?.optJSONArray("stations")
                        ?: throw IllegalArgumentException("Не найден массив станций: требуется поле «stations», «items» или «pack.stations».")
                }
                else -> throw IllegalArgumentException("Ожидался JSON-объект или массив станций.")
            }
            require(array.length() in 1..MAX_IMPORTED_STATIONS) {
                "В пакете должно быть от 1 до $MAX_IMPORTED_STATIONS станций."
            }
            val parsed = mutableListOf<RadioStation>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index)
                    ?: throw IllegalArgumentException("Запись станции №${index + 1} должна быть объектом JSON.")
                val name = sequenceOf("name", "title")
                    .map { key -> item.optString(key).trim() }
                    .firstOrNull { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    .orEmpty()
                val url = sequenceOf("url", "stream_url", "streamUrl", "url_resolved")
                    .map { key -> item.optString(key).trim() }
                    .firstOrNull { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    .orEmpty()
                val tags = item.opt("tags").let { value ->
                    when (value) {
                        is JSONArray -> (0 until value.length()).mapNotNull { value.optString(it).takeIf(String::isNotBlank) }.joinToString(", ")
                        is String -> value.trim()
                        else -> ""
                    }
                }
                val genre = listOf(item.optString("genre").trim(), tags)
                    .filter(String::isNotBlank).distinct().joinToString(" · ")
                    .ifBlank { "Импортированный пресет" }
                require(name.isNotBlank()) { "У станции №${index + 1} не указано название." }
                require(RadioStation.isValidStreamUrl(url)) {
                    "У станции «$name» неверная ссылка. Разрешены только HTTPS URL без логина и пароля."
                }
                val id = item.optString("id").trim().ifBlank { "import_" + url.hashCode().toUInt().toString(16) }
                val metadataUrl = item.optString("metadata_url").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
                require(metadataUrl == null || RadioStation.isValidStreamUrl(metadataUrl)) {
                    "У станции «$name» неверный metadata_url. Разрешён только HTTPS URL."
                }
                val metadataSource = runCatching { MetadataSource.valueOf(item.optString("metadata_source", "ICECAST_JSON").uppercase()) }
                    .getOrDefault(MetadataSource.ICECAST_JSON)
                val station = RadioStation(id, name, url, genre, true, metadataUrl, metadataSource)
                if (parsed.none { sameStation(it, station) }) parsed += station
            }
            require(parsed.isNotEmpty()) { "В JSON-пакете нет корректных станций." }
            return parsed
        }

        /**
         * Accepts a plain UTF-8 JSON pack or a ZIP containing exactly one JSON station file.
         * ZIP entries are streamed in memory; archive paths are never extracted to disk.
         */
        fun decodeImportPayload(bytes: ByteArray): String {
            require(bytes.isNotEmpty()) { "Выбранный файл пуст." }
            val isZip = bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
                (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())
            if (!isZip) {
                require(bytes.size <= MAX_JSON_BYTES) {
                    "JSON-пакет слишком большой (максимум 512 КиБ)."
                }
                return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            }

            require(bytes.size <= MAX_ARCHIVE_BYTES) { "ZIP-пакет слишком большой (максимум 2 МиБ)." }
            var jsonPayload: ByteArray? = null
            var totalUncompressed = 0
            var entryCount = 0
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    require(entryCount <= MAX_ARCHIVE_ENTRIES) { "В ZIP слишком много файлов." }
                    if (!entry.isDirectory) {
                        val isJson = entry.name.substringAfterLast('/').endsWith(".json", ignoreCase = true)
                        val output = if (isJson) java.io.ByteArrayOutputStream() else null
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            totalUncompressed += count
                            require(totalUncompressed <= MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
                                "Распакованный ZIP превышает лимит 1 МиБ."
                            }
                            if (output != null) {
                                require(output.size() + count <= MAX_JSON_BYTES) {
                                    "JSON внутри ZIP превышает лимит 512 КиБ."
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        if (output != null) {
                            require(jsonPayload == null) {
                                "В ZIP найдено несколько JSON-файлов. Оставь один файл со списком станций."
                            }
                            jsonPayload = output.toByteArray()
                        }
                    }
                    zip.closeEntry()
                }
            }
            val payload = jsonPayload
                ?: throw IllegalArgumentException("В ZIP не найден JSON-файл со списком станций.")
            require(payload.isNotEmpty()) { "JSON-файл внутри ZIP пуст." }
            return String(payload, Charsets.UTF_8).removePrefix("\uFEFF")
        }

        /** URL and station-name canonicalization shared by imports, catalog search and storage. */
        fun normalizeUrl(value: String): String {
            val uri = runCatching { java.net.URI(value.trim()).normalize() }.getOrNull()
                ?: return value.trim().trimEnd('/').lowercase(java.util.Locale.ROOT)
            val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT).orEmpty()
            val host = uri.host?.lowercase(java.util.Locale.ROOT).orEmpty()
            val port = when {
                scheme == "https" && uri.port == 443 -> -1
                scheme == "http" && uri.port == 80 -> -1
                else -> uri.port
            }
            val path = uri.path.orEmpty().let { if (it.length > 1) it.trimEnd('/') else it }
            return runCatching {
                java.net.URI(scheme, null, host, port, path, uri.query, null).toASCIIString()
            }.getOrElse { value.trim().trimEnd('/').lowercase(java.util.Locale.ROOT) }
        }

        fun normalizeName(value: String): String =
            value.trim().lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }

        fun sameStation(first: RadioStation, second: RadioStation): Boolean =
            normalizeUrl(first.streamUrl) == normalizeUrl(second.streamUrl) ||
                normalizeName(first.name) == normalizeName(second.name)

        fun deduplicate(stations: List<RadioStation>): List<RadioStation> {
            val urls = HashSet<String>()
            val names = HashSet<String>()
            return stations.filter { station ->
                val url = normalizeUrl(station.streamUrl)
                val name = normalizeName(station.name)
                if (url.isBlank() || name.isBlank() || url in urls || name in names) false
                else {
                    urls += url
                    names += name
                    true
                }
            }
        }

        const val FORMAT = "ivan-radio-stations"
        const val FORMAT_VERSION = 1
        private const val PREFERENCES = "ivan_radio_stations_v1"
        private const val KEY_IMPORTED = "imported_station_pack"
        private const val KEY_CUSTOM = "custom_stations"
        private const val KEY_CURRENT_INDEX = "current_station_index"
        private const val KEY_FAVORITES = "favorite_station_keys"
        private const val MAX_IMPORTED_STATIONS = 250
        private const val MAX_JSON_BYTES = 512 * 1024
        private const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024
        private const val MAX_ARCHIVE_UNCOMPRESSED_BYTES = 1024 * 1024
        private const val MAX_ARCHIVE_ENTRIES = 64
    }
}
