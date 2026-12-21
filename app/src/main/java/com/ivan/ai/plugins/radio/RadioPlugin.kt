package com.ivan.ai.plugins.radio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.api.*

class RadioPlugin : PluginContract {
    override val descriptor = PluginDescriptor(
        PLUGIN_ID, "Интернет-радио", "1.0.0", "Интернет-радиостанции и пользовательские HTTPS-потоки.",
        listOf(
            PluginToolDescriptor(TOOL_PLAY, "Включить", "Запустить выбранную станцию"),
            PluginToolDescriptor(TOOL_PAUSE, "Пауза", "Приостановить воспроизведение"),
            PluginToolDescriptor(TOOL_STOP, "Остановить", "Остановить радио"),
            PluginToolDescriptor(TOOL_NEXT, "Следующая", "Переключить станцию"),
            PluginToolDescriptor(TOOL_PREVIOUS, "Предыдущая", "Предыдущая станция")
        ), setOf(PluginPermission.NETWORK), true
    )
    override fun execute(context: Context?, toolId: String, input: Map<String, String>): PluginResult {
        val ctx = context ?: return PluginResult.Failure("Контекст приложения недоступен.", "NO_CONTEXT")
        val stations = RadioStationStore(ctx).all()
        val store = RadioStationStore(ctx)
        val index = input["index"]?.toIntOrNull()?.coerceIn(0, stations.lastIndex) ?: store.currentIndex()
        val query = input["station"].orEmpty()
        val selected = when (toolId) {
            TOOL_PLAY -> if (query.isBlank()) stations[index] else stations.firstOrNull { it.name.contains(query, true) || it.id.equals(query, true) }
                ?: return PluginResult.Failure("Станция «$query» не найдена. Открой список радио.", "STATION_NOT_FOUND")
            TOOL_NEXT -> stations[(index + 1) % stations.size]
            TOOL_PREVIOUS -> stations[(index - 1 + stations.size) % stations.size]
            TOOL_PAUSE, TOOL_STOP -> null
            else -> return PluginResult.Failure("Неизвестная команда радио.", "UNKNOWN_TOOL")
        }
        if (selected != null) store.setCurrentIndex(stations.indexOf(selected))
        val action = when (toolId) { TOOL_PAUSE -> RadioPlaybackService.ACTION_PAUSE; TOOL_STOP -> RadioPlaybackService.ACTION_STOP; else -> RadioPlaybackService.ACTION_PLAY }
        val intent = Intent(ctx, RadioPlaybackService::class.java).setAction(action)
        selected?.let { intent.putExtra(RadioPlaybackService.EXTRA_NAME, it.name).putExtra(RadioPlaybackService.EXTRA_URL, it.streamUrl) }
        return runCatching {
            if (action == RadioPlaybackService.ACTION_STOP || action == RadioPlaybackService.ACTION_PAUSE) ctx.startService(intent) else ContextCompat.startForegroundService(ctx, intent)
            PluginResult.Success(when (toolId) { TOOL_PAUSE -> "Радио на паузе."; TOOL_STOP -> "Радио остановлено."; else -> "Запускаю: ${selected?.name}." })
        }.getOrElse { PluginResult.Failure("Не удалось управлять радио: ${it.message}", "SERVICE_ERROR") }
    }
    companion object {
        const val PLUGIN_ID = "builtin.radio"
        const val TOOL_PLAY = "play"; const val TOOL_PAUSE = "pause"; const val TOOL_STOP = "stop"
        const val TOOL_NEXT = "next"; const val TOOL_PREVIOUS = "previous"
    }
}
