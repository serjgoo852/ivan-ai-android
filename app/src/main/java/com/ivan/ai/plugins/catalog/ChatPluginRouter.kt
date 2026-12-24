package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginPermission
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import com.ivan.ai.plugins.radio.RadioCommand
import com.ivan.ai.plugins.radio.RadioCommandParser
import com.ivan.ai.plugins.radio.RadioPlugin
import java.io.File
import com.ivan.ai.plugins.timers.TimerCommandParser
import com.ivan.ai.plugins.timers.TimerEngine
import com.ivan.ai.plugins.converters.ConverterCommandParser
import com.ivan.ai.plugins.converters.ConverterEngine
import com.ivan.ai.plugins.converters.ConverterFormatter
import com.ivan.ai.plugins.toys.ToysCommandParser
import com.ivan.ai.plugins.notes.NotesCommand
import com.ivan.ai.plugins.notes.NotesCommandParser
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NoteDeleteResult
import com.ivan.ai.plugins.notes.NotesNavigationCommand
import com.ivan.ai.plugins.notes.NotesNavigationCommandParser
import com.ivan.ai.plugins.ui.NotesScreenController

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
        val isTimerCommand: Boolean = false,
        val isConverterCommand: Boolean = false,
        val isGameCommand: Boolean = false,
        val gameId: String = "wolf_eggs",
        val isNotesCommand: Boolean = false
    )

    private val appContext = context.applicationContext
    private val uiContext get() = AppLanguage.wrap(appContext)
    private fun s(resId: Int, vararg args: Any): String = uiContext.getString(resId, *args)
    private val store = InstalledPluginStore(appContext)
    private val preferences = PluginPreferences(appContext)

    fun tryHandle(prompt: String): ChatResult? {
        val normalized = prompt.trim()

        // Navigation is app-level, not an installed-plugin/LLM command. Resolve it first
        // so typed and speech-transcribed chat requests never become model echo prompts.
        when (NotesNavigationCommandParser.parse(normalized)) {
            NotesNavigationCommand.OPEN -> {
                return runCatching {
                    NotesScreenController.open(appContext)
                    ChatResult(s(R.string.router_notes), "Открываю экран заметок.", isNotesCommand = true)
                }.getOrElse {
                    ChatResult(s(R.string.router_notes), "Не удалось открыть заметки: " +
                        (it.message ?: it.javaClass.simpleName), isNotesCommand = true)
                }
            }
            NotesNavigationCommand.CLOSE -> {
                NotesScreenController.close(appContext)
                return ChatResult(s(R.string.router_notes), "Закрываю экран заметок.", isNotesCommand = true)
            }
            null -> Unit
        }

        val notesPackage = store.notesPackage()
        if (notesPackage != null && preferences.isEnabled(NotesPackage.PLUGIN_ID, true)) {
            // Keep app-owned natural-language aliases available even when an installed
            // older package carries a narrower declarative commandRules list.
            val command = NotesCommandParser.parse(normalized, notesPackage.plugin.commandConfig)
                ?: NotesCommandParser.parse(normalized)
            if (command != null) {
                val notes = NotesStore(appContext)
                val message = when (command) {
                    is NotesCommand.Save -> {
                        val saved = notes.save(command.text, reminderAt = command.reminderAt)
                        if (saved.reminderAt != null) {
                            val whenText = java.text.DateFormat.getDateTimeInstance(
                                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                            ).format(java.util.Date(saved.reminderAt))
                            "Заметка сохранена: ${saved.title}. Напоминание: $whenText"
                        } else "Заметка сохранена: ${saved.title}"
                    }
                    is NotesCommand.Search -> {
                        val matches = notes.search(command.query)
                        if (matches.isEmpty()) "По запросу «${command.query}» заметки не найдены."
                        else "Найдено: " + matches.take(8).joinToString("; ") { it.title }
                    }
                    NotesCommand.ListAll -> {
                        val all = notes.all()
                        if (all.isEmpty()) "Заметок пока нет."
                        else "Ваши заметки:\n" + all.take(12).joinToString("\n") { "• ${it.title}" }
                    }
                    is NotesCommand.Delete -> when (val result = notes.delete(command.target)) {
                        is NoteDeleteResult.Deleted -> "Заметка удалена: ${result.note.title}"
                        NoteDeleteResult.NotFound -> "Не нашёл такую заметку."
                        is NoteDeleteResult.Ambiguous -> "Нашёл несколько заметок с таким названием. Уточните, какую удалить."
                    }
                }
                return ChatResult(s(R.string.router_notes), message, isNotesCommand = true)
            }
        }
        if (ToysCommandParser.looksLikeGameRequest(normalized)) {
            val pack = store.toysPackage()
            if (pack == null) return ChatResult(s(R.string.router_toys), s(R.string.router_toys_missing))
            if (!preferences.isEnabled(pack.id, true)) return ChatResult(s(R.string.router_toys), s(R.string.router_toys_disabled))
            return ChatResult(s(R.string.router_toys), s(R.string.router_game_start), isGameCommand = true, gameId = ToysCommandParser.gameId(normalized))
        }
        val radioCommand = RadioCommandParser.parse(normalized)
        if (radioCommand != null) {
            if (!store.isInstalled(RadioPlugin.PLUGIN_ID)) {
                return ChatResult(s(R.string.router_plugins), s(R.string.router_radio_missing), isRadioCommand = true)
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
                is PluginResult.Success -> ChatResult(s(R.string.router_radio), result.message, isRadioCommand = true)
                is PluginResult.Failure -> ChatResult(
                    s(R.string.router_radio),
                    s(R.string.router_radio_failure, result.message, result.code),
                    isRadioCommand = true
                )
            }
        }
        val timerPack = store.timerPackage()
        val timerCommand = TimerCommandParser.parse(normalized, timerPack?.timerPresets.orEmpty())
        if (timerCommand != null) {
            if (timerPack == null) return ChatResult(
                s(R.string.router_timers),
                s(R.string.router_timers_missing),
                isTimerCommand = true
            )
            if (!preferences.isEnabled(timerPack.id, true)) return ChatResult(
                s(R.string.router_timers),
                s(R.string.router_timers_disabled),
                isTimerCommand = true
            )
            TimerEngine.initialize(appContext)
            return ChatResult(s(R.string.router_timers), TimerEngine.execute(timerCommand), isTimerCommand = true)
        }
        val converterPack = store.convertersPackage()
        val converterCommand = converterPack?.let { ConverterCommandParser.parse(normalized, it.converterCategories) }
        if (converterCommand != null) {
            if (!preferences.isEnabled(converterPack!!.id, true)) return ChatResult(
                s(R.string.router_converters), s(R.string.router_converters_disabled),
                isConverterCommand = true
            )
            val converted = ConverterEngine.convert(converterCommand.value, converterCommand.fromUnit, converterCommand.toUnit)
            val formatted = ConverterFormatter.format(converted)
            val original = ConverterFormatter.format(converterCommand.value)
            return ChatResult(s(R.string.router_converters), "$original ${converterCommand.fromUnit.symbol} = $formatted ${converterCommand.toUnit.symbol}", isConverterCommand = true)
        }
        if (converterPack == null && ConverterCommandParser.looksLikeConversionRequest(normalized)) {
            return ChatResult(s(R.string.router_converters), s(R.string.router_converters_missing), isConverterCommand = true)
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
            normalized.contains("схем", true) -> s(R.string.router_diagram_title_request)
            else -> s(R.string.router_diagram_title_new)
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
        return ChatResult(plugin.descriptor.title, s(R.string.router_diagram_created, plugin.descriptor.title), output)
    }

    companion object {
        private val DIAGRAM_INTENT = Regex(
            "(создай|сделай|нарисуй|построй|сгенерируй).{0,35}(схем|блок.?схем|диаграмм)|" +
                "(схем|блок.?схем|диаграмм).{0,35}(создай|сделай|нарисуй|построй)",
            RegexOption.IGNORE_CASE
        )
    }
}
