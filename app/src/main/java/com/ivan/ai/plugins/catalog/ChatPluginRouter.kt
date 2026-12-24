package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginPermission
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.builtin.DiagramRequestParser
import com.ivan.ai.plugins.builtin.DiagramPngFileStore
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
        val gameId: String = "wolf_eggs"
    )

    private val appContext = context.applicationContext
    private val uiContext get() = AppLanguage.wrap(appContext)
    private fun s(resId: Int, vararg args: Any): String = uiContext.getString(resId, *args)
    private val store = InstalledPluginStore(appContext)
    private val preferences = PluginPreferences(appContext)

    fun tryHandle(prompt: String): ChatResult? {
        val normalized = prompt.trim()

        com.ivan.ai.plugins.notes.NotesChatHandler.handle(appContext, normalized)?.let {
            return ChatResult("Заметки", it)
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
        if (!DiagramRequestParser.looksLikeRequest(normalized)) return null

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
        val plugin = registry.find(pluginId)
            ?: return ChatResult(s(R.string.router_plugins), "PNG-конструктор схемы сейчас недоступен.")

        val request = DiagramRequestParser.parse(
            prompt = normalized,
            fallbackTitle = downloaded?.templateTitle ?: s(R.string.router_diagram_title_request),
            fallbackNodes = downloaded?.templateNodes?.joinToString("\n").orEmpty()
        ) ?: return null

        if (request.nodes.isBlank()) {
            return ChatResult(
                plugin.descriptor.title,
                "Уточните содержимое схемы: перечислите блоки через двоеточие, каждый блок с новой строки. Например: «Создай схему: Начало; Проверка; Завершение»."
            )
        }

        val result = PluginToolDispatcher(registry, preferences).dispatch(
            appContext,
            pluginId,
            if (downloaded == null) SchemaPngPlugin.TOOL_RENDER else DownloadedSchemaPngPlugin.TOOL_RENDER,
            mapOf(
                "title" to request.title,
                "nodes" to request.nodes,
                "direction" to request.direction,
                "shape" to request.shape,
                "palette" to request.palette
            )
        )
        if (result is PluginResult.Failure) {
            val message = when (result.code) {
                "DISABLED" -> "PNG-конструктор выключен. Включите его в менеджере плагинов."
                "RENDER_FAILED" -> "Не удалось построить схему: ${result.message}"
                else -> "Ошибка PNG-плагина (${result.code}): ${result.message}"
            }
            return ChatResult(plugin.descriptor.title, message)
        }
        val outputBytes = (result as PluginResult.Success).outputBytes
            ?: return ChatResult(plugin.descriptor.title, "Плагин не вернул изображение PNG. Повторите запрос.")
        if (outputBytes.isEmpty()) {
            return ChatResult(plugin.descriptor.title, "Получен пустой PNG-файл. Повторите запрос.")
        }
        val output = runCatching {
            DiagramPngFileStore(File(appContext.filesDir, "ivan_diagram_images")).save(outputBytes)
        }.getOrElse { error ->
            return ChatResult(
                plugin.descriptor.title,
                "Схема создана, но не удалось сохранить её в истории чата: ${error.message ?: error.javaClass.simpleName}. Откройте PNG-конструктор в менеджере плагинов и сохраните файл через системный выбор места."
            )
        }
        return ChatResult(plugin.descriptor.title, s(R.string.router_diagram_created, plugin.descriptor.title), output)
    }

}