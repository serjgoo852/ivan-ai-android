package com.ivan.ai.plugins.catalog

import com.ivan.ai.plugins.notes.NotesPackage
import org.json.JSONObject

/** Parsed, data-only package selected by the user. */
sealed class PluginInstallPayload {
    data class Data(val pack: PluginPackage) : PluginInstallPayload()
    data class Notes(val pack: NotesPackage) : PluginInstallPayload()

    companion object {
        fun parseJson(json: String): PluginInstallPayload {
            val root = JSONObject(json)
            val pluginId = root.optJSONObject("plugin")?.optString("id").orEmpty()
            return if (pluginId == NotesPackage.PLUGIN_ID) Notes(NotesPackage.parse(json))
            else Data(PluginPackage.parse(json))
        }
    }
}
