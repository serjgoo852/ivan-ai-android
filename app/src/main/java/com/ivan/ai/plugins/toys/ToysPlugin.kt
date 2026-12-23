package com.ivan.ai.plugins.toys

import com.ivan.ai.plugins.api.PluginContract
import com.ivan.ai.plugins.api.PluginDescriptor
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginToolDescriptor

class ToysPlugin : PluginContract {
    override val descriptor = PluginDescriptor(
        id = PLUGIN_ID,
        title = "Игрушки",
        version = "1.0.0",
        description = "Две офлайн-игры: «Волк и яйца» и «Тетрис». Локальные рекорды и синтезируемые звуки.",
        tools = listOf(
            PluginToolDescriptor("wolf_eggs", "Волк и яйца", "Запускает ретро-игру."),
            PluginToolDescriptor("tetris", "Тетрис", "Запускает Тетрис с выбором мелодии.")
        ),
        enabledByDefault = true
    )
    override fun execute(context: android.content.Context?, toolId: String, input: Map<String, String>): PluginResult =
        when (toolId) {
            "wolf_eggs", "tetris" -> PluginResult.Success("Открой игру через чат Ivan AI.")
            else -> PluginResult.Failure("Неизвестная игра.", "NOT_FOUND")
        }
    companion object { const val PLUGIN_ID = "ivan.plugin.toys" }
}
