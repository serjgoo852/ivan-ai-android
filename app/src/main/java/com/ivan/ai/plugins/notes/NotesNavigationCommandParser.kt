package com.ivan.ai.plugins.notes

import java.util.Locale

/** Explicit voice/chat navigation commands. Save-note phrases are intentionally not matched. */
enum class NotesNavigationCommand { OPEN, CLOSE }

object NotesNavigationCommandParser {
    private val noteNouns = setOf("заметку", "заметки", "пометку", "пометки")

    /**
     * Normalize speech and typed chat input identically before either can reach the LLM.
     * Only the complete two-token command (or an exact duplicated Vosk result) is consumed.
     */
    fun parse(input: String): NotesNavigationCommand? {
        val normalized = input
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("^\\s*иван\\b"), "")
            .replace(Regex("[\\p{P}\\p{S}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return null

        val words = normalized.split(' ')
        val commandWords = if (words.size == 4 &&
            words.take(2) == words.drop(2)) words.take(2) else words
        if (commandWords.size != 2 || commandWords[1] !in noteNouns) return null

        return when (commandWords[0]) {
            "открой" -> NotesNavigationCommand.OPEN
            "закрой" -> NotesNavigationCommand.CLOSE
            else -> null
        }
    }
}
