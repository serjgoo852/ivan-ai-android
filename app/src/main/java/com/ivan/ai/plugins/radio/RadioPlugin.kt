package com.ivan.ai.plugins.radio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.api.*
import com.ivan.ai.plugins.catalog.PluginStation

class RadioPlugin(private val stations: List<PluginStation> = DEFAULT_STATIONS) : PluginContract {
    override val descriptor = PluginDescriptor(
        id = PLUGIN_ID, title = "Интернет-радио", version = "1.0.0",
        description = "Отдельный устанавливаемый пакет интернет-радио. Воспроизведение продолжится при выключенном экране.",
        tools = listOf(
            PluginToolDescriptor(TOOL_LIST, "Список станций", "Показывает радиоканалы из установленного пакета."),
            PluginToolDescriptor(TOOL_PLAY, "Включить станцию", "Запускает выбранную радиостанцию."),
            PluginToolDescriptor(TOOL_STOP, "Остановить радио", "Останавливает воспроизведение.")
        ),
        requiredPermissions = emptySet(), enabledByDefault = true
    )

    override fun execute(context: Context?, toolId: String, input: Map<String, String>): PluginResult {
        val app = context?.applicationContext ?: return PluginResult.Failure("Нет контекста приложения.", "NO_CONTEXT")
        return when (toolId) {
            TOOL_LIST -> PluginResult.Success(stationList())
            TOOL_STOP -> {
                app.startService(Intent(app, RadioPlaybackService::class.java).setAction(RadioPlaybackService.ACTION_STOP))
                PluginResult.Success("Радио остановлено.")
            }
            TOOL_PLAY -> {
                val index = input["station"]?.toIntOrNull()?.minus(1)
                    ?: return PluginResult.Failure("Укажите номер станции.", "INVALID_STATION")
                val station = stations.getOrNull(index)
                    ?: return PluginResult.Failure("Такой станции нет. Напишите «Открой радио», чтобы увидеть список.", "INVALID_STATION")
                val play = Intent(app, RadioPlaybackService::class.java).apply {
                    action = RadioPlaybackService.ACTION_PLAY
                    putExtra(RadioPlaybackService.EXTRA_NAME, station.name)
                    putExtra(RadioPlaybackService.EXTRA_URL, station.url)
                }
                ContextCompat.startForegroundService(app, play)
                PluginResult.Success("Запускаю «${station.name}». При выключенном экране радио продолжит играть. Пауза и остановка доступны в уведомлении.")
            }
            else -> PluginResult.Failure("Неизвестная команда радио.", "UNKNOWN_TOOL")
        }
    }

    fun stationList() = buildString {
        append("Выбери радиостанцию — напиши её номер:\n")
        stations.forEachIndexed { index, station -> append("${index + 1}. ${station.name} — ${station.genre}\n") }
        append("\nНапример: «Включи радио 2».")
    }

    companion object {
        const val PLUGIN_ID = "radio.internet"
        const val TOOL_LIST = "list"
        const val TOOL_PLAY = "play"
        const val TOOL_STOP = "stop"
        val DEFAULT_STATIONS = listOf(
            PluginStation("Radio Paradise", "разнообразная музыка", "https://stream.radioparadise.com/mp3-128"),
            PluginStation("SomaFM Groove Salad", "ambient / chill", "https://ice.somafm.com/groovesalad"),
            PluginStation("SomaFM Indie Pop Rocks!", "indie / alternative", "https://ice.somafm.com/indiepop")
        )
    }
}
