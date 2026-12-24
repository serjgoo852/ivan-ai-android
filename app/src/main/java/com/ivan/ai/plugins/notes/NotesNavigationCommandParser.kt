package com.ivan.ai.plugins.notes

/** Explicit voice navigation commands. Save-note phrases are intentionally not matched. */
enum class NotesNavigationCommand { OPEN, CLOSE }

object NotesNavigationCommandParser {
    fun parse(input: String): NotesNavigationCommand? {
        val normalized = input.trim()
            .replace(Regex("^иван(?:[,;:–—.!?\\-]+)?\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
            .trimStart(',', ';', ':', '–', '—', '-')
            .trimEnd('.', '!', '?', ',', ':', ';', '–', '—', '-')
            .trim()
            .replace(Regex("\\s+"), " ")
        // Vosk may emit the same final phrase once as an utterance segment and again
        // as its final result. Collapse only an exact duplicated navigation phrase;
        // do not consume longer natural-language requests.
        val commandText = normalized.lowercase().let { value ->
            val words = value.split(" ")
            if (words.size == 4 && words.take(2) == words.drop(2)) words.take(2).joinToString(" ")
            else value
        }
        return when (commandText) {
            "открой заметки", "открой заметку" -> NotesNavigationCommand.OPEN
            "закрой заметки", "закрой заметку" -> NotesNavigationCommand.CLOSE
            else -> null
        }
    }
}
