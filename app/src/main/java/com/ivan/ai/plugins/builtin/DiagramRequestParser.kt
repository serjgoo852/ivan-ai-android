package com.ivan.ai.plugins.builtin

import java.util.Locale

data class DiagramRequest(
    val title: String,
    val nodes: String,
    val direction: String,
    val shape: String,
    val palette: String
)

/** Parses only explicit diagram requests; ordinary prompts remain untouched. */
object DiagramRequestParser {
    private val intent = Regex(
        "(создай|сделай|нарисуй|построй|сгенерируй).{0,45}(схем|блок.?схем|диаграмм)|" +
            "(схем|блок.?схем|диаграмм).{0,45}(создай|сделай|нарисуй|построй|сгенерируй)",
        RegexOption.IGNORE_CASE
    )

    fun looksLikeRequest(prompt: String): Boolean = intent.containsMatchIn(prompt.trim())

    fun parse(
        prompt: String,
        fallbackTitle: String = "Новая схема",
        fallbackNodes: String = ""
    ): DiagramRequest? {
        val normalized = prompt.trim()
        if (!looksLikeRequest(normalized)) return null

        val body = normalized.substringAfter(':', "").trim()
        val nodes = if (body.isNotBlank()) {
            body.replace("\r\n", "\n").replace('\r', '\n')
                .split(Regex("[,;\\n]+"))
                .map { part ->
                    part.trim()
                        .replace(Regex("^(?:[-*•▪◦]|\\d{1,2}[.)])\\s*"), "")
                        .trim()
                }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        } else fallbackNodes.trim()

        val lower = normalized.lowercase(Locale.ROOT).replace('ё', 'е')
        val direction = if (
            lower.contains("горизонт") || lower.contains("слева направо") ||
            lower.contains("по горизонтали")
        ) "horizontal" else "vertical"
        val shape = when {
            lower.contains("овал") || lower.contains("эллипс") -> "oval"
            lower.contains("прямоуголь") -> "rectangle"
            else -> "rounded"
        }
        val palette = when {
            lower.contains("зелен") -> "green"
            lower.contains("янтар") || lower.contains("оранж") -> "amber"
            lower.contains("темн") -> "dark"
            else -> "blue"
        }
        val title = when {
            fallbackTitle.isNotBlank() -> fallbackTitle
            lower.contains("диаграмм") -> "Диаграмма"
            else -> "Блок-схема"
        }
        return DiagramRequest(title, nodes, direction, shape, palette)
    }
}
