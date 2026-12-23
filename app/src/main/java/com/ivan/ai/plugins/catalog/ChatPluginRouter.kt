package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginPermission
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import com.ivan.ai.plugins.radio.RadioCommand
import com.ivan.ai.plugins.radio.RadioCommandParser
import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.notes.NotesCommand
import com.ivan.ai.plugins.notes.NotesCommandParser
import com.ivan.ai.plugins.notes.NotesCommandConfig
import com.ivan.ai.plugins.notes.NotesPlugin
import com.ivan.ai.plugins.notes.NotesStore
import java.io.File
import com.ivan.ai.plugins.timers.TimerCommandParser
import com.ivan.ai.plugins.timers.TimerEngine
import com.ivan.ai.plugins.converters.ConverterCommandParser
import com.ivan.ai.plugins.converters.ConverterEngine
import com.ivan.ai.plugins.converters.ConverterFormatter
import com.ivan.ai.plugins.toys.ToysCommandParser

/**
 * Narrow chat intent router for installed plugins.
 * Handles explicit radio controls and diagram-generation requests; ordinary prompts stay on Gemma.
 */
class ChatPluginRouter(context: Context) {
    data class ChatResult(
        val pluginTitle: String,
        val message: String,
        val file: File? = null,
        val isRadioCommand: Boolean = false,
        val isNotesCommand: Boolean = false,
        val isTimerCommand: Boolean = false,
        val isConverterCommand: Boolean = false,
        val isGameCommand: Boolean = false,
        val gameId: String = "wolf_eggs"
    )

    private val appContext = context.applicationContext
    private val store = InstalledPluginStore(appContext)
    private val preferences = PluginPreferences(appContext)

    fun tryHandle(prompt: String): ChatResult? {
        val normalized = prompt.trim()
        if (ToysCommandParser.looksLikeGameRequest(normalized)) {
            val pack = store.toysPackage()
            if (pack == null) return ChatResult("Игрушки", "Плагин «Игрушки» не установлен. Импортируй ivan-toys.json из раздела «Плагины».")
            if (!preferences.isEnabled(pack.id, true)) return ChatResult("Игрушки", "Плагин «Игрушки» выключен. Включи его в разделе «Плагины».")
            return ChatResult("Игрушки", "Запускаю игру.", isGameCommand = true, gameId = ToysCommandParser.gameId(normalized))
        }
        val timerPack = store.timerPackage()
        val timerCommand = TimerCommandParser.parse(normalized, timerPack?.timerPresets.orEmpty())
        if (timerCommand != null) {
            if (timerPack == null) return ChatResult(
                "Таймеры",
                "Плагин «Таймеры» не установлен. Импортируй ivan-timers-1.0.0.zip в разделе «Плагины».",
                isTimerCommand = true
            )
            if (!preferences.isEnabled(timerPack.id, true)) return ChatResult(
                "Таймеры",
                "Плагин «Таймеры» выключен. Включи его в разделе «Плагины».",
                isTimerCommand = true
            )
            TimerEngine.initialize(appContext)
            return ChatResult("Таймеры", TimerEngine.execute(timerCommand), isTimerCommand = true)
        }
        val converterPack = store.convertersPackage()
        val converterCommand = converterPack?.let { ConverterCommandParser.parse(normalized, it.converterCategories) }
        if (converterCommand != null) {
            if (!preferences.isEnabled(converterPack!!.id, true)) return ChatResult(
                "Конвертеры", "Плагин «Конвертеры» выключен. Включи его в разделе «Плагины».",
                isConverterCommand = true
            )
            val converted = ConverterEngine.convert(converterCommand.value, converterCommand.fromUnit, converterCommand.toUnit)
            val formatted = ConverterFormatter.format(converted)
            val original = ConverterFormatter.format(converterCommand.value)
            return ChatResult("Конвертеры", "$original ${converterCommand.fromUnit.symbol} = $formatted ${converterCommand.toUnit.symbol}", isConverterCommand = true)
        }
        if (converterPack == null && ConverterCommandParser.looksLikeConversionRequest(normalized)) {
            return ChatResult("Конвертеры", "Плагин «Конвертеры» не установлен. Импортируй ivan-converters-1.0.0.zip в разделе «Плагины».", isConverterCommand = true)
        }
        val notesInstalled = store.isInstalled(NotesPlugin.PLUGIN_ID)
        val notesEnabled = notesInstalled && preferences.isEnabled(NotesPlugin().descriptor)
        if (notesEnabled) {
            val notesStore = NotesStore(appContext)
            val notesConfig = store.notesPackage()?.plugin?.commandConfig ?: NotesCommandConfig()
            val exactMatches = if (notesConfig.exactLookupEnabled) notesStore.findExactTitleOrTag(normalized) else emptyList()
            if (exactMatches.isNotEmpty()) {
                val message = if (exactMatches.size == 1) {
                    val note = exactMatches.single()
                    "Заметка «${note.title}»:\n${note.text}"
                } else {
                    "Найдено несколько заметок с таким заголовком или тегом:\n" +
                        exactMatches.joinToString("\n\n") { "• ${it.title} [${it.id}]\n${it.text}" }
                }
                return ChatResult("Заметки", message, isNotesCommand = true)
            }

            val commands = NotesCommandParser.parseSequence(normalized, notesConfig)
            if (commands.isNotEmpty()) {
                val registry = PluginRegistry().apply { register(NotesPlugin()) }
                val dispatcher = PluginToolDispatcher(registry, preferences)
                val messages = commands.map { command ->
                    val (tool, input) = when (command) {
                        is NotesCommand.Save -> NotesPlugin.TOOL_SAVE to mapOf("text" to command.text)
                        is NotesCommand.Search -> NotesPlugin.TOOL_SEARCH to mapOf("query" to command.query)
                        NotesCommand.ListAll -> NotesPlugin.TOOL_LIST to emptyMap()
                        is NotesCommand.Delete -> NotesPlugin.TOOL_DELETE to mapOf("target" to command.target)
                    }
                    when (val result = dispatcher.dispatch(appContext, NotesPlugin.PLUGIN_ID, tool, input)) {
                        is PluginResult.Success -> result.message
                        is PluginResult.Failure -> "Плагин «Заметки» не выполнил команду: ${result.message}"
                    }
                }
                return ChatResult("Заметки", messages.joinToString("\n\n"), isNotesCommand = true)
            }
        }


        val radioCommand = RadioCommandParser.parse(normalized)
        if (radioCommand != null) {
            if (!store.isInstalled(RadioPlugin.PLUGIN_ID)) {
                return ChatResult("Плагины", "Плагин «Интернет-радио» не установлен. Установи его JSON-пакетом в разделе «Плагины».", isRadioCommand = true)
            }
            val registry = PluginRegistry().apply { register(RadioPlugin()) }
            val tool = when (radioCommand) {
                is RadioCommand.Play -> RadioPlugin.TOOL_PLAY
                RadioCommand.Pause -> RadioPlugin.TOOL_PAUSE
                RadioCommand.Stop -> RadioPlugin.TOOL_STOP
                RadioCommand.Next -> RadioPlugin.TOOL_NEXT
                RadioCommand.Previous -> RadioPlugin.TOOL_PREVIOUS
            }
            val input = if (radioCommand is RadioCommand.Play && !radioCommand.stationQuery.isNullOrBlank()) {
                mapOf("station" to radioCommand.stationQuery)
            } else emptyMap()
            val result = PluginToolDispatcher(
                registry, preferences, grantedPermissions = setOf(PluginPermission.NETWORK)
            ).dispatch(appContext, RadioPlugin.PLUGIN_ID, tool, input)
            return when (result) {
                is PluginResult.Success -> ChatResult("Интернет-радио", result.message, isRadioCommand = true)
                is PluginResult.Failure -> ChatResult(
                    "Интернет-радио",
                    "Не удалось выполнить команду радио: ${result.message} (код: ${result.code})",
                    isRadioCommand = true
                )
            }
        }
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
            body.split(Regex("[\n;]+")).map { it.trim() }.filter { it.isNotBlank() }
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
