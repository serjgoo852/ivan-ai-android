package com.ivan.ai.plugins.radio

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

object RadioStationCatalog {
    fun search(query: String, limit: Int = 12): List<RadioStation> {
        require(query.isNotBlank()) { "Укажи название или жанр." }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val endpoint = "https://de1.api.radio-browser.info/json/stations/search?name=$encoded&tag=$encoded&limit=${limit.coerceIn(1, 25)}&hidebroken=true&order=clickcount&reverse=true"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IvanAI-Radio/1.1")
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(connection.responseCode in 200..299) { "Каталог вернул HTTP ${connection.responseCode}" }
            val json = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            val found = mutableListOf<RadioStation>()
            for (i in 0 until json.length()) {
                val item = json.optJSONObject(i) ?: continue
                val stream = item.optString("url_resolved").ifBlank { item.optString("url") }.trim()
                if (!RadioStation.isValidStreamUrl(stream)) continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                if (!isStreamReachable(stream)) continue
                found += RadioStation(
                    "catalog_" + stream.hashCode().toUInt().toString(16),
                    name,
                    stream,
                    item.optString("tags").split(",").firstOrNull().orEmpty().ifBlank { "Радио из каталога" },
                    true
                )
                if (found.size >= limit) break
            }
            return found
        } finally {
            connection.disconnect()
        }
    }

    fun isStreamReachable(streamUrl: String): Boolean {
        if (!RadioStation.isValidStreamUrl(streamUrl)) return false
        val connection = runCatching { URL(streamUrl).openConnection() as HttpURLConnection }.getOrNull() ?: return false
        return try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.instanceFollowRedirects = true
            connection.requestMethod = "GET"
            connection.setRequestProperty("Range", "bytes=0-0")
            connection.setRequestProperty("Icy-MetaData", "0")
            connection.connect()
            val code = connection.responseCode
            if (code in 200..299 || code == 206) {
                runCatching { connection.inputStream.use { it.read() } }
                true
            } else false
        } catch (_: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }
}
