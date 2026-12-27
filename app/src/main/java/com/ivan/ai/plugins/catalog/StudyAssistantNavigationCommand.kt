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
        "открыть учебник",
        "открыть учебный помощник",
        "открыть учебного помощника",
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
    private val openVerbs = setOf(
        "открой", "откройте", "открыть", "запусти", "запустите", "запустить",
        "покажи", "покажите", "показать", "перейди", "перейдите", "перейти"
    )
    private val targetFillers = setOf("мне", "пожалуйста", "приложение", "раздел", "в")
    private val openTargets = setOf(
        "учебник",
        "учеба",
        "учебный помощник",
        "учебного помощника",
        "помощник",
        "помощник 8 9",
        "помощник восемь девять"
    ).map { it.split(' ') }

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

        if (matchesAny(normalized, closeCommands)) return Action.CLOSE
        if (matchesAny(normalized, openCommands) || matchesOpenTarget(normalized)) return Action.OPEN
        return null
    }

    /**
     * Accept a narrowly scoped verb + destination form, including optional
     * polite words, the word "приложение", and an optional 8–9 grade suffix.
     * Extra unrelated words are rejected to avoid hijacking ordinary questions.
     */
    private fun matchesOpenTarget(tokens: List<String>): Boolean {
        val remainder = tokens.toMutableList()
        while (remainder.isNotEmpty() && remainder.first() in openVerbs) {
            remainder.removeAt(0)
            while (remainder.isNotEmpty() && remainder.first() in targetFillers) {
                remainder.removeAt(0)
            }
            if (remainder.isEmpty()) return false
            if (isOpenTarget(remainder)) return true
            // Allow ASR to repeat the complete verb + target phrase.
            val nextVerb = remainder.indexOfFirst { it in openVerbs }
            if (nextVerb <= 0) return false
            if (remainder.take(nextVerb).all { it in trailingFillers }) {
                remainder.subList(0, nextVerb).clear()
            } else {
                return false
            }
        }
        return isOpenTarget(remainder)
    }

    private fun isOpenTarget(tokens: List<String>): Boolean {
        val cleaned = tokens.dropLastWhile { it in trailingFillers }
        if (cleaned.isEmpty()) return false
        return openTargets.any { target ->
            cleaned == target ||
                (cleaned.size == target.size + 2 &&
                    cleaned.take(target.size) == target &&
                    cleaned.drop(target.size) == listOf("8", "9")) ||
                (cleaned.size == target.size + 2 &&
                    cleaned.take(target.size) == target &&
                    cleaned.drop(target.size) == listOf("восемь", "девять"))
        }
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
            while (remainder.size >= command.size && remainder.take(command.size) == command) {
                repeat(command.size) { remainder.removeAt(0) }
            }
            remainder.isEmpty() || remainder.all { it in trailingFillers }
        }
}
