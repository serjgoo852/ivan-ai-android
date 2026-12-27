package com.ivan.ai.plugins.radio

import org.json.JSONArray
import org.json.JSONObject

enum class MetadataSource { ICY, ICECAST_JSON, SHOUTCAST_JSON, NONE }

data class RadioTrackMetadata(val stationName: String, val artist: String? = null, val title: String? = null, val source: MetadataSource = MetadataSource.NONE) {
    val hasTrack: Boolean get() = !artist.isNullOrBlank() || !title.isNullOrBlank()
    val trackLabel: String get() = if (hasTrack) listOfNotNull(artist?.takeIf(String::isNotBlank), title?.takeIf(String::isNotBlank)).joinToString(" — ") else "Тег недоступен"
    val searchQuery: String? get() = if (hasTrack) listOfNotNull(artist?.takeIf(String::isNotBlank), title?.takeIf(String::isNotBlank)).joinToString(" - ") else null
}

object RadioTrackParser {
    /** Extract StreamTitle from ICY blocks with either quote style or an unquoted value. */
    fun parseIcyBlock(stationName: String, block: String): RadioTrackMetadata {
        val match = Regex("""(?is)StreamTitle\s*=\s*(?:'((?:\\.|[^'])*)'|"((?:\\.|[^"])*)"|([^;]*))\s*;""")
            .find(block) ?: return RadioTrackMetadata(stationName, source = MetadataSource.ICY)
        val raw = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
        val title = raw.replace("\\'", "'").replace("\\\"", "\"").replace("\\\\", "\\").trim()
        return parse(stationName, title, MetadataSource.ICY)
    }

    fun parse(stationName: String, streamTitle: String?, source: MetadataSource = MetadataSource.ICY): RadioTrackMetadata {
        val value = streamTitle?.replace('\u0000', ' ')?.trim().orEmpty()
        if (value.isBlank()) return RadioTrackMetadata(stationName, source = source)
        val separator = listOf(" - ", " – ", " — ").firstOrNull { value.contains(it) }
        if (separator == null) return RadioTrackMetadata(stationName, title = value, source = source)
        val parts = value.split(separator, limit = 2)
        return RadioTrackMetadata(stationName, parts.getOrNull(0)?.trim()?.takeIf(String::isNotBlank), parts.getOrNull(1)?.trim()?.takeIf(String::isNotBlank), source)
    }
}

object RadioJsonParser {
    private val titleKeys = setOf("title", "streamtitle", "songtitle", "yp_currently_playing", "current_song", "now_playing")
    private val artistKeys = setOf("artist", "creator", "performer")
    fun parse(json: String, stationName: String, source: MetadataSource): RadioTrackMetadata {
        require(source == MetadataSource.ICECAST_JSON || source == MetadataSource.SHOUTCAST_JSON) { "Для JSON требуется источник ICECAST_JSON или SHOUTCAST_JSON" }
        val root = JSONObject(json)
        val title = findValue(root, titleKeys)
        val artist = findValue(root, artistKeys)
        if (artist.isNullOrBlank()) return RadioTrackParser.parse(stationName, title, source)
        val normalizedTitle = title?.let { raw ->
            val prefix = listOf(" - ", " – ", " — ").firstOrNull { raw.startsWith(artist + it, ignoreCase = true) }
            if (prefix == null) raw else raw.substring(artist.length + prefix.length).trim()
        }
        return RadioTrackMetadata(stationName, artist, normalizedTitle, source)
    }
    private fun findValue(value: Any?, keys: Set<String>): String? = when (value) {
        is JSONObject -> {
            val names = value.keys()
            var found: String? = null
            while (names.hasNext() && found.isNullOrBlank()) {
                val key = names.next()
                val child = value.opt(key)
                if (key.lowercase() in keys && child is String && child.isNotBlank()) found = child.trim()
                if (found.isNullOrBlank()) found = findValue(child, keys)
            }
            found
        }
        is JSONArray -> {
            var found: String? = null
            for (i in 0 until value.length()) { found = findValue(value.opt(i), keys); if (!found.isNullOrBlank()) break }
            found
        }
        else -> null
    }
}
