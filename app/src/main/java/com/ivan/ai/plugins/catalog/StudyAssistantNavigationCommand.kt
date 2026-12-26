package com.ivan.ai.plugins.catalog

/** Exact navigation phrases understood by chat text and voice input. */
object StudyAssistantNavigationCommand {
    enum class Action { OPEN, CLOSE }

    private val openCommands = setOf(
        "открой учебный помощник",
        "открой учебного помощника",
        "запусти пожалуйста учебного помощника",
        "открой учебник",
        "учебник",
        "учеба",
        "открой помощник",
        "помощник 8 9"
    )

    private val closeCommands = setOf(
        "закрой учебный помощник",
        "закрой учебного помощника",
        "закрой учебник",
        "закрой помощник",
        "назад в чат",
        "верни чат"
    )

    fun parse(text: String): Action? {
        val normalized = text.lowercase()
            .replace('ё', 'е')
            .replace(Regex("[–—−]"), "-")
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) return null
        val command = normalized.replace("-", " ").replace(Regex("\\s+"), " ").trim()
        return when (command) {
            in openCommands -> Action.OPEN
            in closeCommands -> Action.CLOSE
            else -> null
        }
    }
}
