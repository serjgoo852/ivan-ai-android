package com.ivan.ai.plugins.notes

/** Explicit voice navigation commands. Save-note phrases are intentionally not matched. */
enum class NotesNavigationCommand { OPEN, CLOSE }

object NotesNavigationCommandParser {
    fun parse(input: String): NotesNavigationCommand? {
        val normalized = input.trim()
            .replace(Regex("^иван(?:[,;:–—.!?\\-]+)?\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
            .trimEnd('.', '!', '?', ',', ':', ';', '–', '—', '-')
            .trim()
            .replace(Regex("\\s+"), " ")
        return when (normalized.lowercase()) {
            "открой заметки", "открой заметку" -> NotesNavigationCommand.OPEN
            "закрой заметки", "закрой заметку" -> NotesNavigationCommand.CLOSE
            else -> null
        }
    }
}
