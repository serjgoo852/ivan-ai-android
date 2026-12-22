package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import org.json.JSONArray

data class TimerPreset(val id: String, val title: String, val durationSeconds: Int)

/**
 * Data-only plugin package. It can select an engine already compiled into Ivan AI;
 * it cannot provide executable code.
 */
data class PluginPackage(
    val id: String,
    val title: String,
    val description: String,
    val version: String,
    val engine: String,
    val templateTitle: String = "",
    val templateNodes: List<String> = emptyList(),
    val timerPresets: List<TimerPreset> = emptyList()
) {
    companion object {
        const val FORMAT = "ivan-plugin-pack"
        const val TIMER_PLUGIN_ID = "ivan.plugin.timers"
        const val RADIO_PLUGIN_ID = "builtin.radio"
        const val ENGINE_SCHEMA_PNG = "schema_png"
        const val ENGINE_RADIO = "radio"
        const val ENGINE_TIMERS = "timers"
        const val MAX_PACKAGE_BYTES = 32 * 1024
        const val MAX_PACKAGES = 30

        fun parse(json: String): PluginPackage {
            require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES) {
                "Plugin package is empty or too large."
            }
            val obj = JSONObject(json)
            val format = obj.optString("format", "").trim()
            require(format.isEmpty() || format == FORMAT) {
                "Неподдерживаемый формат пакета плагина: $format"
            }
            val pluginObj = obj.optJSONObject("plugin") ?: JSONObject()
            // Root values take precedence; nested plugin values are the fallback.
            val id = obj.optString("id", "").trim()
                .ifBlank { pluginObj.optString("id", "").trim() }
            val name = obj.optString("name", "").trim()
                .ifBlank { pluginObj.optString("name", "").trim() }
            val title = obj.optString("title", "").trim()
                .ifBlank { pluginObj.optString("title", "").trim() }
                .ifBlank { name }
                .ifBlank { pluginObj.optString("name", "").trim() }
            val description = obj.optString("description", "").trim()
                .ifBlank { pluginObj.optString("description", "Встроенный плагин Ivan AI.").trim() }
            val version = obj.optString("version", "").trim()
                .ifBlank { pluginObj.optString("version", "").trim() }
            val engine = obj.optString("engine", "").trim()
                .ifBlank { pluginObj.optString("engine", "").trim() }
            require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
            require(title.isNotBlank() && title.length <= 80) { "Invalid plugin title." }
            require(description.isNotBlank() && description.length <= 240) { "Invalid plugin description." }
            require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Invalid plugin version." }
            when (engine) {
                ENGINE_SCHEMA_PNG -> {
                    val templateTitle = obj.getString("templateTitle").trim()
                    val nodesJson = obj.getJSONArray("templateNodes")
                    require(templateTitle.isNotBlank() && templateTitle.length <= 80) { "Invalid template title." }
                    require(nodesJson.length() in 1..12) { "A template must contain 1 to 12 blocks." }
                    val nodes = (0 until nodesJson.length()).map { index ->
                        nodesJson.getString(index).trim().also {
                            require(it.isNotBlank() && it.length <= 100) { "Invalid template block." }
                        }
                    }
                    return PluginPackage(id, title, description, version, engine, templateTitle, nodes)
                }
                ENGINE_RADIO -> {
                    require(id == RADIO_PLUGIN_ID) { "Radio package has an unexpected plugin id." }
                    return PluginPackage(id, title, description, version, engine)
                }
                ENGINE_TIMERS -> {
                    require(id == TIMER_PLUGIN_ID) { "Timer package has an unexpected plugin id." }
                    val items = obj.optJSONArray("presets") ?: pluginObj.optJSONArray("presets") ?: JSONArray()
                    require(items.length() <= 16) { "Too many timer presets." }
                    val presets = (0 until items.length()).map { i ->
                        val item = items.getJSONObject(i)
                        val presetId = item.getString("id").trim()
                        val presetTitle = item.optString("title", item.optString("name", "")).trim()
                        val seconds = item.getInt("durationSeconds")
                        require(presetId.matches(Regex("[a-z0-9][a-z0-9_-]{0,31}"))) { "Invalid timer preset id." }
                        require(presetTitle.isNotBlank() && presetTitle.length <= 48) { "Invalid timer preset title." }
                        require(seconds in 1..86400) { "Timer preset duration is out of range." }
                        TimerPreset(presetId, presetTitle, seconds)
                    }
                    return PluginPackage(id, title, description, version, engine, timerPresets = presets)
                }
                else -> error("Неподдерживаемый движок плагина «$engine».")
            }
        }
    }

    fun toJson(): String = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("description", description)
        put("version", version)
        put("engine", engine)
        if (engine == ENGINE_SCHEMA_PNG) {
            put("templateTitle", templateTitle)
            put("templateNodes", org.json.JSONArray(templateNodes))
        }
        if (engine == ENGINE_TIMERS) {
            put("presets", JSONArray().apply {
                timerPresets.forEach { preset ->
                    put(JSONObject().put("id", preset.id).put("title", preset.title)
                        .put("durationSeconds", preset.durationSeconds))
                }
            })
        }
    }.toString()
}
