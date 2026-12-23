package com.ivan.ai.radio.plugin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class RadioStationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ivan_radio_stations_v1", Context.MODE_PRIVATE)
    fun all(): List<RadioStation> {
        val custom = runCatching {
            val array = JSONArray(prefs.getString(KEY_CUSTOM, "[]"))
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                runCatching { RadioStation(item.getString("id"), item.getString("name"), item.getString("url"), item.optString("genre", "Моя станция"), true) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        return custom
    }
    fun currentIndex(): Int = prefs.getInt(KEY_CURRENT_INDEX, 0).coerceIn(0, (all().size - 1).coerceAtLeast(0))
    fun setCurrentIndex(index: Int) { prefs.edit().putInt(KEY_CURRENT_INDEX, index.coerceIn(0, (all().size - 1).coerceAtLeast(0))).apply() }
    fun add(name: String, url: String, genre: String = "Моя станция"): RadioStation {
        require(name.isNotBlank()) { "Укажи название станции." }
        require(RadioStation.isValidStreamUrl(url)) { "Нужна корректная HTTPS-ссылка на аудиопоток." }
        val station = RadioStation("user_" + url.trim().hashCode().toUInt().toString(16), name.trim(), url.trim(), genre.trim().ifBlank { "Моя станция" }, true)
        val current = all().filter { it.userAdded }.filterNot { it.streamUrl == station.streamUrl }
        val array = JSONArray()
        (current + station).forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.streamUrl).put("genre", it.genre)) }
        prefs.edit().putString(KEY_CUSTOM, array.toString()).apply()
        return station
    }
    companion object { private const val KEY_CUSTOM = "custom_stations"; private const val KEY_CURRENT_INDEX = "current_station_index" }
}
