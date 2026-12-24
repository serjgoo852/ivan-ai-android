package com.ivan.ai.plugins.notes

import java.util.Locale

/** Explicit app-level Notes navigation commands shared by chat and offline voice input. */
enum class NotesNavigationCommand { OPEN, CLOSE }

object NotesNavigationCommandParser {
    private val openWords = setOf("открой", "откройте", "открыть")
    private val closeWords = setOf("закрой", "закройте", "закрыть")
    private val noteNouns = setOf(
        "заметку", "заметки", "заметка", "заметок",
        "пометку", "пометки", "пометка", "пометок"
    )
    // Vosk may repeat a completed segment or add short polite/filler words around it.
    private val harmlessWords = setOf("иван", "эй", "ну", "пожалуйста", "же", "мне")

    /** Stable text shown in diagnostics immediately before command matching. */
    fun normalize(input: String): String = input
        .lowercase(Locale.ROOT)
        .replace('ё', 'е')
        .replace(Regex("[\\p{P}\\p{S}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    fun parse(input: String): NotesNavigationCommand? = parseNormalized(normalize(input))

    fun parseNormalized(normalized: String): NotesNavigationCommand? {
        val words = normalized.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return null

        val commands = words.mapNotNull { word ->
            when (word) {
                in openWords -> NotesNavigationCommand.OPEN
                in closeWords -> NotesNavigationCommand.CLOSE
                else -> null
            }
        }.distinct()
        if (commands.size != 1 || words.none { it in noteNouns }) return null

        // Every token must belong to the command, a recognized noun, or a harmless
        // speech filler. This tolerates duplicated Vosk segments without consuming
        // ordinary requests such as "закрой заметку после прочтения".
        if (words.any { it !in openWords && it !in closeWords && it !in noteNouns && it !in harmlessWords }) {
            return null
        }
        return commands.single()
    }
}
