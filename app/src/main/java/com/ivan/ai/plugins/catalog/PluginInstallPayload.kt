package com.ivan.ai.plugins.catalog

import com.ivan.ai.plugins.notes.NotesPackage
import org.json.JSONObject

/** Parsed, data-only package selected by the user. */
sealed class PluginInstallPayload {
    data class Data(val pack: PluginPackage) : PluginInstallPayload()
    data class Notes(val pack: NotesPackage) : PluginInstallPayload()

    companion object {
        /**
         * Shared JSON dispatcher for both direct JSON imports and ZIP manifests.
         * Notes are parsed as Notes only when their exact plugin id is present.
         */
        fun parseJson(json: String): PluginInstallPayload {
            val root = JSONObject(json)
            val format = root.optString("format", "").trim()
            require(format.isEmpty() || format == PluginPackage.FORMAT) {
                "Неподдерживаемый формат пакета плагина: $format"
            }

            val pluginObj = root.optJSONObject("plugin") ?: JSONObject()
            // Accept both legacy flat packages and packages with plugin metadata nested.
            val pluginId = root.optString("id", "").trim()
                .ifBlank { pluginObj.optString("id", "").trim() }
            val engine = root.optString("engine", "").trim()
                .ifBlank { pluginObj.optString("engine", "").trim() }

            return when {
                pluginId == NotesPackage.PLUGIN_ID ->
                    Notes(NotesPackage.parse(json))

                pluginId == PluginPackage.TIMER_PLUGIN_ID ->
                    Data(PluginPackage.parse(json))

                pluginId == PluginPackage.CONVERTER_PLUGIN_ID ->
                    Data(PluginPackage.parse(json))

                pluginId == PluginPackage.TOYS_PLUGIN_ID ->
                    Data(PluginPackage.parse(json))

                pluginId == PluginPackage.RADIO_PLUGIN_ID ->
                    Data(PluginPackage.parse(json))

                // Schema-PNG packages are data-only templates with package-specific ids.
                engine == PluginPackage.ENGINE_SCHEMA_PNG ->
                    Data(PluginPackage.parse(json))

                engine == PluginPackage.ENGINE_CONVERTERS ->
                    Data(PluginPackage.parse(json))

                engine == PluginPackage.ENGINE_TOYS ->
                    Data(PluginPackage.parse(json))

                engine == PluginPackage.ENGINE_STUDY_ASSISTANT ->
                    Data(PluginPackage.parse(json))

                else -> error(
                    "Плагин ${pluginId.ifBlank { "(без id)" }} пока не поддерживается этой сборкой"
                )
            }
        }
    }
}
