package com.ivan.ai.plugins.builtin

import android.content.Context
import com.ivan.ai.plugins.api.PluginContract
import com.ivan.ai.plugins.api.PluginDescriptor
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginToolDescriptor

class SchemaPngPlugin : PluginContract {
    override val descriptor = PluginDescriptor(
        id = PLUGIN_ID,
        title = "PNG-конструктор схем",
        version = "1.0.0",
        description = "Создание блок-схем и технических диаграмм локально на устройстве.",
        tools = listOf(PluginToolDescriptor(TOOL_RENDER, "Создать PNG", "Рисует блоки и соединяющие стрелки.")),
        enabledByDefault = true
    )

    override fun execute(context: Context?, toolId: String, input: Map<String, String>): PluginResult {
        if (toolId != TOOL_RENDER) return PluginResult.Failure("Unknown tool.", "NOT_FOUND")
        return runCatching {
            val bytes = SchemaPngRenderer.renderPng(
                title = input["title"].orEmpty(),
                rawNodes = input["nodes"].orEmpty(),
                direction = input["direction"] ?: "vertical",
                shape = input["shape"] ?: "rounded",
                paletteName = input["palette"] ?: "blue"
            )
            PluginResult.Success("PNG diagram created.", bytes, "image/png")
        }.getOrElse {
            PluginResult.Failure(it.message ?: "Could not render diagram.", "RENDER_FAILED")
        }
    }

    companion object {
        const val PLUGIN_ID = "diagram.png"
        const val TOOL_RENDER = "render"
    }
}
