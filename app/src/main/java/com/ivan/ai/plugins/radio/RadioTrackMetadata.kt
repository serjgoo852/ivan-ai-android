package com.ivan.ai.plugins.radio

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.CharacterCodingException

enum class MetadataSource { ICY, ICECAST_JSON, SHOUTCAST_JSON, NONE }

data class RadioTrackMetadata(val stationName: String, val artist: String? = null, val title: String? = null, val source: MetadataSource = MetadataSource.NONE, val status: String? = null) {
    val hasTrack: Boolean get() = !artist.isNullOrBlank() || !title.isNullOrBlank()
    val trackLabel: String get() = if (hasTrack) listOfNotNull(artist?.takeIf(String::isNotBlank), title?.takeIf(String::isNotBlank)).joinToString(" — ") else status ?: "Тег недоступен"
    val searchQuery: String? get() = if (hasTrack) listOfNotNull(artist?.takeIf(String::isNotBlank), title?.takeIf(String::isNotBlank)).joinToString(" - ") else null
}

object RadioTrackParser {
    /** Decode UTF-8 when valid; fall back to legacy ISO-8859-1. */
    fun parseIcyBytes(stationName: String, bytes: ByteArray): RadioTrackMetadata {
        val decoded = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            // Legacy Russian-language radio servers commonly encode ICY blocks as Windows-1251.
            // ISO-8859-1 is retained as the final fallback for Western European stations.
            val cyrillic = runCatching {
                Charset.forName("windows-1251").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
            val cyrillicText = cyrillic.orEmpty()
            val cyrillicLetters = cyrillicText.count { it in '\u0400'..'\u04FF' }
            val letters = cyrillicText.count { it.isLetter() }
            // Avoid misclassifying Western Latin-1 accents (e.g. Björk) as Cyrillic.
            if (letters > 0 && cyrillicLetters.toDouble() / letters >= 0.35) cyrillicText
            else String(bytes, Charsets.ISO_8859_1)
        }
        return parseIcyBlock(stationName, decoded)
    }

    /** Extract StreamTitle from ICY blocks with either quote style or an unquoted value. */
    fun parseIcyBlock(stationName: String, block: String): RadioTrackMetadata {
        // Some non-compliant servers omit the final semicolon or terminate the
        // metadata block immediately after the quoted StreamTitle value.
        val match = Regex("""(?is)StreamTitle\s*=\s*(?:'((?:\\.|[^'])*)'|"((?:\\.|[^"])*)"|([^;]*?))\s*(?:;|$)""")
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
