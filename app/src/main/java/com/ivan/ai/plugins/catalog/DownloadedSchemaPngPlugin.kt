package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.plugins.api.PluginContract
import com.ivan.ai.plugins.api.PluginDescriptor
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.api.PluginToolDescriptor
import com.ivan.ai.plugins.builtin.SchemaPngRenderer

class DownloadedSchemaPngPlugin(val pack: PluginPackage) : PluginContract {
    override val descriptor = PluginDescriptor(
        id = pack.id,
        title = pack.title,
        version = pack.version,
        description = pack.description,
        tools = listOf(PluginToolDescriptor(TOOL_RENDER, "Создать PNG", "Создаёт схему по шаблону.")),
        enabledByDefault = true
    )

    override fun execute(context: Context?, toolId: String, input: Map<String, String>): PluginResult {
        if (toolId != TOOL_RENDER) return PluginResult.Failure("Unknown tool.", "NOT_FOUND")
        return runCatching {
            val title = input["title"].orEmpty().ifBlank { pack.templateTitle }
            val nodes = input["nodes"].orEmpty().ifBlank { pack.templateNodes.joinToString("\n") }
            PluginResult.Success(
                "PNG diagram created.",
                SchemaPngRenderer.renderPng(
                    title = title,
                    rawNodes = nodes,
                    direction = input["direction"] ?: "vertical",
                    shape = input["shape"] ?: "rounded",
                    paletteName = input["palette"] ?: "blue"
                ),
                "image/png"
            )
        }.getOrElse {
            PluginResult.Failure(it.message ?: "Could not render diagram.", "RENDER_FAILED")
        }
    }

    companion object {
        const val TOOL_RENDER = "render"
    }
}
