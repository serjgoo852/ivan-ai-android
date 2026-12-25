package com.ivan.ai.plugins.catalog

/** Explicit navigation phrases understood by the chat and overlay. */
object StudyAssistantNavigationCommand {
    enum class Action { OPEN, CLOSE }

    fun parse(text: String): Action? {
        val normalized = text.lowercase()
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) return null
        val mentionsStudy = normalized.contains("учебн") &&
            (normalized.contains("помощник") || normalized.contains("ассистент"))
        if (!mentionsStudy) return null
        val close = listOf("закрой", "закрыть", "выйди", "выход", "сверни", "назад").any(normalized::contains)
        val open = listOf("открой", "открыть", "запусти", "запустить", "перейди", "перейти").any(normalized::contains)
        return when {
            close -> Action.CLOSE
            open -> Action.OPEN
            else -> null
        }
    }
}
