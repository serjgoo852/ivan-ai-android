package com.ivan.ai.plugins.catalog

import java.util.Locale

/** Navigation phrases understood by chat text and finalized voice transcripts. */
object StudyAssistantNavigationCommand {
    enum class Action { OPEN, CLOSE }

    private val openCommands = setOf(
        "открой учебный помощник",
        "открой учебного помощника",
        "открой мне учебник",
        "открой пожалуйста учебник",
        "открой пожалуйста учебный помощник",
        "открой учебник",
        "запусти учебный помощник",
        "запусти учебного помощника",
        "запусти пожалуйста учебного помощника",
        "учебник",
        "учеба",
        "открой помощник",
        "помощник 8 9",
        "помощник восемь девять"
    ).map { it.split(' ') }

    private val closeCommands = setOf(
        "закрой учебный помощник",
        "закрой учебного помощника",
        "закрой учебник",
        "закрой помощник",
        "назад в чат",
        "верни чат"
    ).map { it.split(' ') }

    private val leadingFillers = setOf("иван", "эй", "ну", "пожалуйста")
    private val trailingFillers = setOf("пожалуйста", "иван")

    fun parse(text: String): Action? {
        val tokens = text.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("[–—−-]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter(String::isNotBlank)
        if (tokens.isEmpty()) return null

        val normalized = tokens.dropWhile { it in leadingFillers }
            .dropLastWhile { it in trailingFillers }
        if (normalized.isEmpty()) return null

        if (matchesAny(normalized, openCommands)) return Action.OPEN
        if (matchesAny(normalized, closeCommands)) return Action.CLOSE
        return null
    }

    /**
     * ASR may append the same final utterance twice when it joins Vosk segments.
     * Accept only a command at the start, optionally repeated as a whole, with
     * a small allowlist of conversational words around it. Never match a command
     * buried inside an ordinary sentence.
     */
    private fun matchesAny(tokens: List<String>, commands: List<List<String>>): Boolean =
        commands.any { command ->
            val remainder = tokens.toMutableList()
            while (remainder.size >= command.size &&
                remainder.take(command.size) == command
            ) {
                repeat(command.size) { remainder.removeAt(0) }
            }
            remainder.isEmpty() || remainder.all { it in trailingFillers }
        }
}
