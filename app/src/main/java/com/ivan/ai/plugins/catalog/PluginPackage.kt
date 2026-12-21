package com.ivan.ai.plugins.catalog

import org.json.JSONObject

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
    val templateTitle: String,
    val templateNodes: List<String>
) {
    companion object {
        const val ENGINE_SCHEMA_PNG = "schema_png"
        const val MAX_PACKAGE_BYTES = 32 * 1024
        const val MAX_PACKAGES = 30

        fun parse(json: String): PluginPackage {
            require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES) {
                "Plugin package is empty or too large."
            }
            val obj = JSONObject(json)
            val id = obj.getString("id")
            val title = obj.getString("title").trim()
            val description = obj.getString("description").trim()
            val version = obj.getString("version").trim()
            val engine = obj.getString("engine")
            val templateTitle = obj.getString("templateTitle").trim()
            val nodesJson = obj.getJSONArray("templateNodes")
            require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id." }
            require(title.isNotBlank() && title.length <= 80) { "Invalid plugin title." }
            require(description.isNotBlank() && description.length <= 240) { "Invalid plugin description." }
            require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Invalid plugin version." }
            require(engine == ENGINE_SCHEMA_PNG) { "Unsupported plugin engine." }
            require(templateTitle.isNotBlank() && templateTitle.length <= 80) { "Invalid template title." }
            require(nodesJson.length() in 1..12) { "A template must contain 1 to 12 blocks." }
            val nodes = (0 until nodesJson.length()).map { index ->
                nodesJson.getString(index).trim().also {
                    require(it.isNotBlank() && it.length <= 100) { "Invalid template block." }
                }
            }
            return PluginPackage(id, title, description, version, engine, templateTitle, nodes)
        }
    }

    fun toJson(): String = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("description", description)
        put("version", version)
        put("engine", engine)
        put("templateTitle", templateTitle)
        put("templateNodes", org.json.JSONArray(templateNodes))
    }.toString()
}
