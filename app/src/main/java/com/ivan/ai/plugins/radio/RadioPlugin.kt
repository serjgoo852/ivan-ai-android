package com.ivan.ai.plugins.radio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.api.*

class RadioPlugin : PluginContract {
    override val descriptor = PluginDescriptor(
        PLUGIN_ID, "Интернет-радио", "1.1.0", "Интернет-радиостанции и пользовательские HTTPS-потоки.",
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
        val store = RadioStationStore(ctx)
        val stations = store.all()
        val query = input["station"].orEmpty().trim()
        val index = input["index"]?.toIntOrNull()?.coerceIn(0, (stations.size - 1).coerceAtLeast(0))
            ?: store.currentIndex()
        if ((toolId == TOOL_PLAY || toolId == TOOL_NEXT || toolId == TOOL_PREVIOUS) && stations.isEmpty()) {
            return PluginResult.Failure("Список радиостанций пуст. Открой радио и найди станции в каталоге.", "NO_STATIONS")
        }
        val selected = when (toolId) {
            TOOL_PLAY -> if (query.isBlank()) stations.getOrNull(index) else
                stations.firstOrNull { it.name.contains(query, true) || it.id.equals(query, true) }
                    ?: return PluginResult.Failure("Станция «$query» не найдена. Открой список радио.", "STATION_NOT_FOUND")
            TOOL_NEXT -> stations[(index + 1) % stations.size]
            TOOL_PREVIOUS -> stations[(index - 1 + stations.size) % stations.size]
            TOOL_PAUSE, TOOL_STOP -> null
            else -> return PluginResult.Failure("Неизвестная команда радио.", "UNKNOWN_TOOL")
        }
        if (selected != null) store.setCurrentIndex(stations.indexOf(selected))
        val action = when (toolId) {
            TOOL_PAUSE -> RadioPlaybackService.ACTION_PAUSE
            TOOL_STOP -> RadioPlaybackService.ACTION_STOP
            else -> RadioPlaybackService.ACTION_PLAY
        }
        val intent = Intent(ctx, RadioPlaybackService::class.java).setAction(action)
        selected?.let { intent.putExtra(RadioPlaybackService.EXTRA_NAME, it.name).putExtra(RadioPlaybackService.EXTRA_URL, it.streamUrl) }
        return runCatching {
            if (action == RadioPlaybackService.ACTION_STOP || action == RadioPlaybackService.ACTION_PAUSE) {
                ctx.startService(intent)
            } else {
                ContextCompat.startForegroundService(ctx, intent)
            }
            PluginResult.Success(when (toolId) {
                TOOL_PAUSE -> "Радио на паузе."
                TOOL_STOP -> "Радио остановлено."
                else -> "Подключаю станцию «${selected?.name}». Состояние появится в окне радио."
            })
        }.getOrElse {
            PluginResult.Failure("Не удалось запустить службу радио: ${it.localizedMessage ?: it.javaClass.simpleName}", "SERVICE_START_FAILED")
        }
    }

    companion object {
        const val PLUGIN_ID = "builtin.radio"
        const val TOOL_PLAY = "play"
        const val TOOL_PAUSE = "pause"
        const val TOOL_STOP = "stop"
        const val TOOL_NEXT = "next"
        const val TOOL_PREVIOUS = "previous"
    }
}
