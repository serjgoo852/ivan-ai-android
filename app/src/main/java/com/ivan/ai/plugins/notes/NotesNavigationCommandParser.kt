package com.ivan.ai.plugins.notes

import java.util.Locale

/** Explicit app-level Notes navigation commands shared by typed and speech-transcribed chat. */
enum class NotesNavigationCommand { OPEN, CLOSE }

object NotesNavigationCommandParser {
    private val openWords = setOf("открой", "открыть", "запусти", "запустить", "покажи", "показать", "разверни", "отобрази", "включи", "включить")
    private val closeWords = setOf("закрой", "закрыть", "скрой", "спрячь", "сверни", "выключи", "выключить")
    private val noteNouns = setOf("заметку", "заметки")
    private val harmlessWords = setOf("иван", "эй", "ну", "пожалуйста")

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
        if (words.any { it !in openWords && it !in closeWords && it !in noteNouns && it !in harmlessWords }) return null
        return commands.single()
    }
}
