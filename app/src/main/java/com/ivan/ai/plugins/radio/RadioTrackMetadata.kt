package com.ivan.ai.plugins.radio

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.CharacterCodingException

enum class MetadataSource { ICY, ICECAST_JSON, SHOUTCAST_JSON, NONE }

data class RadioTrackMetadata(val stationName: String, val artist: String? = null, val title: String? = null, val source: MetadataSource = MetadataSource.NONE, val downloadUrl: String? = null) {
    val hasTrack: Boolean get() = !artist.isNullOrBlank() || !title.isNullOrBlank()
    val trackLabel: String get() = if (hasTrack) listOfNotNull(artist?.takeIf(String::isNotBlank), title?.takeIf(String::isNotBlank)).joinToString(" — ") else "Тег недоступен"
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
            val cyrillicLetters = cyrillic.orEmpty().count { it in '\u0400'..'\u04FF' }
            val letters = cyrillic.orEmpty().count { it.isLetter() }
            // Avoid misclassifying Western Latin-1 accents (e.g. Björk) as Cyrillic.
            if (letters > 0 && cyrillicLetters.toDouble() / letters >= 0.35) cyrillic.orEmpty()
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
    // audio_url is intentionally excluded: station payloads often use it for the live stream.
    // Only track/file-specific keys may authorize a download; MIME validation happens later.
    private val downloadUrlKeys = setOf("download_url", "track_url", "file_url")
    fun parse(json: String, stationName: String, source: MetadataSource): RadioTrackMetadata {
        require(source == MetadataSource.ICECAST_JSON || source == MetadataSource.SHOUTCAST_JSON) { "Для JSON требуется источник ICECAST_JSON или SHOUTCAST_JSON" }
        val root = JSONObject(json)
        val title = findValue(root, titleKeys)
        val artist = findValue(root, artistKeys)
        val track = if (artist.isNullOrBlank()) {
            RadioTrackParser.parse(stationName, title, source)
        } else {
            val normalizedTitle = title?.let { raw ->
                val prefix = listOf(" - ", " – ", " — ").firstOrNull { raw.startsWith(artist + it, ignoreCase = true) }
                if (prefix == null) raw else raw.substring(artist.length + prefix.length).trim()
            }
            RadioTrackMetadata(stationName, artist, normalizedTitle, source)
        }
        // A URL is trusted only when it is in the same JSON object as the exact
        // artist/title pair. Recursive global lookup can otherwise pair the current
        // song with a download URL from a nested history/playlist entry.
        val downloadUrl = findDownloadUrlForTrack(root, track.artist, track.title, source)
        return track.copy(downloadUrl = downloadUrl)
    }

    private fun findDownloadUrlForTrack(
        value: Any?,
        expectedArtist: String?,
        expectedTitle: String?,
        source: MetadataSource
    ): String? {
        if (expectedTitle.isNullOrBlank()) return null
        return when (value) {
            is JSONObject -> {
                val localTitle = findDirectValue(value, titleKeys)
                val localArtist = findDirectValue(value, artistKeys)
                val localTrack = if (localArtist.isNullOrBlank()) {
                    RadioTrackParser.parse("", localTitle, source)
                } else {
                    val normalizedTitle = localTitle?.let { raw ->
                        val prefix = listOf(" - ", " – ", " — ").firstOrNull {
                            raw.startsWith(localArtist + it, ignoreCase = true)
                        }
                        if (prefix == null) raw else raw.substring(localArtist.length + prefix.length).trim()
                    }
                    RadioTrackMetadata("", localArtist, normalizedTitle, source)
                }
                val sameArtist = localTrack.artist.orEmpty().trim().equals(expectedArtist.orEmpty().trim(), ignoreCase = true)
                val sameTitle = localTrack.title.orEmpty().trim().equals(expectedTitle.trim(), ignoreCase = true)
                val directUrl = findDirectValue(value, downloadUrlKeys)
                val matchingUrl = if (sameArtist && sameTitle) directUrl?.let(::validatedDownloadUrl) else null
                if (matchingUrl != null) matchingUrl
                else {
                    val names = value.keys()
                    var found: String? = null
                    while (names.hasNext() && found.isNullOrBlank()) {
                        found = findDownloadUrlForTrack(value.opt(names.next()), expectedArtist, expectedTitle, source)
                    }
                    found
                }
            }
            is JSONArray -> {
                var found: String? = null
                for (i in 0 until value.length()) {
                    found = findDownloadUrlForTrack(value.opt(i), expectedArtist, expectedTitle, source)
                    if (!found.isNullOrBlank()) break
                }
                found
            }
            else -> null
        }
    }

    private fun findDirectValue(value: JSONObject, keys: Set<String>): String? {
        val names = value.keys()
        while (names.hasNext()) {
            val key = names.next()
            val child = value.opt(key)
            if (key.lowercase() in keys && child is String && child.isNotBlank()) return child.trim()
        }
        return null
    }

    private fun validatedDownloadUrl(value: String): String? = runCatching { val uri = java.net.URI(value.trim()); require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null); uri.toASCIIString() }.getOrNull()
    private fun findValue(value: Any?, keys: Set<String>): String? {
        return when (value) {
            is JSONObject -> {
                // Prefer values owned by this record before descending into nested
                // history/playlist objects, which may contain older track metadata.
                val names = value.keys()
                var direct: String? = null
                while (names.hasNext() && direct.isNullOrBlank()) {
                    val key = names.next()
                    val child = value.opt(key)
                    if (key.lowercase() in keys && child is String && child.isNotBlank()) direct = child.trim()
                }
                if (!direct.isNullOrBlank()) {
                    direct
                } else {
                    val nestedNames = value.keys()
                    var found: String? = null
                    while (nestedNames.hasNext() && found.isNullOrBlank()) {
                        found = findValue(value.opt(nestedNames.next()), keys)
                    }
                    found
                }
            }
            is JSONArray -> {
                var found: String? = null
                for (i in 0 until value.length()) {
                    found = findValue(value.opt(i), keys)
                    if (!found.isNullOrBlank()) break
                }
                found
            }
            else -> null
        }
    }
}
