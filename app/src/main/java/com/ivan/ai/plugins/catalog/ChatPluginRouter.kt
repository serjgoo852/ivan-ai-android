package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import java.io.File

/**
 * Routes explicit visual-output requests to installed data-only plugins.
 * Plugin implementations remain inside the app; JSON packages provide versioned
 * metadata, templates and renderer configuration without executable code.
 */
class ChatPluginRouter(context: Context) {
    data class ChatResult(val pluginTitle: String, val message: String, val file: File?)

    private val appContext = context.applicationContext
    private val store = InstalledPluginStore(appContext)
    private val preferences = PluginPreferences(appContext)

    fun tryHandle(prompt: String): ChatResult? {
        val normalized = prompt.trim()
        val installed = store.all()
        val registry = PluginRegistry()
        registry.register(SchemaPngPlugin())
        installed.forEach { pack ->
            runCatching {
                when (pack.engine) {
                    PluginPackage.ENGINE_RADIO -> registry.register(RadioPlugin(pack.stations))
                    PluginPackage.ENGINE_SCHEMA_PNG, PluginPackage.ENGINE_DIAGRAM_PRO ->
                        registry.register(DownloadedSchemaPngPlugin(pack))
                }
            }
        }

        val radioPackage = installed.firstOrNull { it.id == RadioPlugin.PLUGIN_ID && it.engine == PluginPackage.ENGINE_RADIO }
        val radio = radioPackage?.let { RadioPlugin(it.stations) }
        val pendingRadioChoice = appContext.getSharedPreferences("ivan_radio_plugin", Context.MODE_PRIVATE)
            .getBoolean("awaiting_station_choice", false)
        if (radio != null && (RADIO_INTENT.containsMatchIn(normalized) || (pendingRadioChoice && normalized.matches(Regex("#?\\d+"))))) {
            val dispatcher = PluginToolDispatcher(registry, preferences)
            val stop = RADIO_STOP.containsMatchIn(normalized)
            val stationNumber = Regex("(?:радио|станц\\w*)\\s*#?\\s*(\\d+)", RegexOption.IGNORE_CASE)
                .find(normalized)?.groupValues?.getOrNull(1)
                ?: Regex("^\\s*#?(\\d+)\\s*$").find(normalized)?.groupValues?.getOrNull(1)
            val tool = when {
                stop -> RadioPlugin.TOOL_STOP
                stationNumber != null -> RadioPlugin.TOOL_PLAY
                else -> RadioPlugin.TOOL_LIST
            }
            appContext.getSharedPreferences("ivan_radio_plugin", Context.MODE_PRIVATE).edit()
                .putBoolean("awaiting_station_choice", tool == RadioPlugin.TOOL_LIST).apply()
            val result = dispatcher.dispatch(appContext, RadioPlugin.PLUGIN_ID, tool,
                if (stationNumber == null) emptyMap() else mapOf("station" to stationNumber))
            val message = when (result) {
                is PluginResult.Success -> result.message
                is PluginResult.Failure -> "Плагин «Интернет-радио»: ${result.message}"
            }
            return ChatResult(radio.descriptor.title, message, null)
        }
        if (radio == null && (RADIO_INTENT.containsMatchIn(normalized) || (pendingRadioChoice && normalized.matches(Regex("#?\\d+"))))) return ChatResult("Плагины", "Сначала установи плагин «Интернет-радио» в разделе «Плагины».", null)
        if (!VISUAL_INTENT.containsMatchIn(normalized)) return null

        // Prefer the professional renderer when it is installed; otherwise use
        // the built-in PNG renderer. Do not select an arbitrary downloaded plugin.
        val downloaded = installed.firstOrNull {
            it.engine == PluginPackage.ENGINE_DIAGRAM_PRO
        }
        val pluginId = downloaded?.id ?: SchemaPngPlugin.PLUGIN_ID
        val plugin = registry.find(pluginId) ?: return null
        val dispatcher = PluginToolDispatcher(registry, preferences)

        val nodes = extractDiagramItems(normalized).ifEmpty {
            downloaded?.templateNodes.orEmpty()
        }.take(12)
        if (nodes.isEmpty()) return null

        val title = extractTitle(normalized).ifBlank {
            when {
                normalized.contains("инфограф", true) -> "Инфографика"
                normalized.contains("архитектур", true) -> "Архитектура системы"
                normalized.contains("процесс", true) -> "Карта процесса"
                else -> downloaded?.templateTitle ?: "Схема по запросу"
            }
        }

        val result = dispatcher.dispatch(
            appContext,
            pluginId,
            if (downloaded == null) SchemaPngPlugin.TOOL_RENDER else DownloadedSchemaPngPlugin.TOOL_RENDER,
            mapOf("title" to title, "nodes" to nodes.joinToString("\n"))
        )
        if (result !is PluginResult.Success || result.mimeType != "image/png") return null
        val outputBytes = result.outputBytes ?: return null
        if (outputBytes.isEmpty()) return null

        val output = File(appContext.cacheDir, "plugin_visual_${System.currentTimeMillis()}.png")
        output.writeBytes(outputBytes)
        return ChatResult(
            plugin.descriptor.title,
            "Готово. Плагин «${plugin.descriptor.title}» создал изображение PNG.",
            output
        )
    }

    private fun extractDiagramItems(prompt: String): List<String> {
        val body = prompt.substringAfter(':', prompt).trim()
        val explicitLines = body.lineSequence()
            .map { it.trim().replace(Regex("^(?:[-*•]+|\\d+[.)])\\s*"), "") }
            .filter { it.length in 3..100 }
            .filterNot { line ->
                line.matches(Regex("(?i)(создай|сделай|нарисуй|построй|сгенерируй).*")) ||
                    line.startsWith("стиль:", true) ||
                    line.startsWith("формат:", true) ||
                    line.startsWith("требования:", true)
            }
            .distinct()
            .take(12)
            .toList()
        if (explicitLines.size >= 2) return explicitLines

        return body.split(Regex("[.!?;\\n]+"))
            .map { it.trim().replace(Regex("^(?:[-*•]+|\\d+[.)])\\s*"), "") }
            .filter { it.length in 3..100 }
            .distinct()
            .take(12)
    }

    private fun extractTitle(prompt: String): String {
        val firstLine = prompt.lineSequence().firstOrNull()?.trim().orEmpty()
        val quoted = Regex("[«“\"]([^»”\"]{3,80})[»”\"]").find(firstLine)?.groupValues?.getOrNull(1)
        if (!quoted.isNullOrBlank()) return quoted
        return firstLine
            .replace(Regex("(?i)^(создай|сделай|нарисуй|построй|сгенерируй)\\s+"), "")
            .take(80)
            .trim()
            .trimEnd('.', ':')
    }

    companion object {
        private val RADIO_INTENT = Regex("(радио|радиостанц|радиоканал|включи\\s+музык|останови\\s+радио|выключи\\s+радио)", RegexOption.IGNORE_CASE)
        private val RADIO_STOP = Regex("(останови|выключи|поставь\\s+на\\s+стоп).*радио|радио.*(останови|выключи)", RegexOption.IGNORE_CASE)
        private val VISUAL_INTENT = Regex(
            "(создай|сделай|нарисуй|построй|сгенерируй|подготовь).{0,55}" +
                "(схем|блок.?схем|диаграмм|инфографик|карт[уы]\\s+процесс|архитектурн\\w*\\s+(схем|карт))|" +
                "(схем|блок.?схем|диаграмм|инфографик|карту\\s+процесс).{0,55}" +
                "(создай|сделай|нарисуй|построй|сгенерируй|подготовь)",
            RegexOption.IGNORE_CASE
        )
    }
}
