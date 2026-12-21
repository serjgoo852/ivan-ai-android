package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import java.io.File

/**
 * Narrow chat intent router for installed plugins.
 * It intercepts only explicit diagram-generation requests; all other prompts stay on Gemma.
 */
class ChatPluginRouter(context: Context) {
    data class ChatResult(val pluginTitle: String, val message: String, val file: File)

    private val appContext = context.applicationContext
    private val store = InstalledPluginStore(appContext)
    private val preferences = PluginPreferences(appContext)

    fun tryHandle(prompt: String): ChatResult? {
        val normalized = prompt.trim()
        if (!DIAGRAM_INTENT.containsMatchIn(normalized)) return null

        val registry = PluginRegistry()
        registry.register(SchemaPngPlugin())
        store.all().forEach { pack ->
            runCatching { registry.register(DownloadedSchemaPngPlugin(pack)) }
        }
        val downloaded = store.all().firstOrNull {
            it.engine == PluginPackage.ENGINE_SCHEMA_PNG &&
                (normalized.contains("рабоч", true) || normalized.contains("процесс", true))
        }
        val pluginId = downloaded?.id ?: SchemaPngPlugin.PLUGIN_ID
        val plugin = registry.find(pluginId) ?: return null
        val dispatcher = PluginToolDispatcher(registry, preferences)
        val body = normalized.substringAfter(':', "").trim()
        val nodes = if (body.isNotBlank()) {
            body.split(Regex("[\\n;]+")).map { it.trim() }.filter { it.isNotBlank() }
                .take(12).joinToString("\n")
        } else downloaded?.templateNodes?.joinToString("\n").orEmpty()
        val title = when {
            downloaded != null -> downloaded.templateTitle
            normalized.contains("схем", true) -> "Схема по запросу"
            else -> "Новая схема"
        }
        val result = dispatcher.dispatch(
            appContext,
            pluginId,
            if (downloaded == null) SchemaPngPlugin.TOOL_RENDER else DownloadedSchemaPngPlugin.TOOL_RENDER,
            mapOf("title" to title, "nodes" to nodes)
        )
        if (result !is PluginResult.Success) return null
        val outputBytes = result.outputBytes ?: return null
        if (outputBytes.isEmpty()) return null
        val output = File(appContext.cacheDir, "plugin_diagram_${System.currentTimeMillis()}.png")
        output.writeBytes(outputBytes)
        return ChatResult(plugin.descriptor.title, "Готово. Плагин «${plugin.descriptor.title}» создал схему PNG.", output)
    }

    companion object {
        private val DIAGRAM_INTENT = Regex(
            "(создай|сделай|нарисуй|построй|сгенерируй).{0,35}(схем|блок.?схем|диаграмм)|" +
                "(схем|блок.?схем|диаграмм).{0,35}(создай|сделай|нарисуй|построй)",
            RegexOption.IGNORE_CASE
        )
    }
}
