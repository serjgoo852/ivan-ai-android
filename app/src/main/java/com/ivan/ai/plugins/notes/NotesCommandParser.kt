package com.ivan.ai.plugins.notes

sealed class NotesCommand {
    data class Save(val text: String) : NotesCommand()
    data class Search(val query: String) : NotesCommand()
    object ListAll : NotesCommand()
    data class Delete(val target: String) : NotesCommand()
}

/** Matches only explicit Russian notes commands; ordinary chat stays on the model route. */
object NotesCommandParser {
    fun parse(input: String): NotesCommand? {
        val command = input.trim().replace(Regex("^иван[, ]+", RegexOption.IGNORE_CASE), "").trim()
        val listCommand = command.trimEnd('.', '!', '?').trim()
        if (listCommand.equals("покажи заметки", ignoreCase = true) ||
            listCommand.equals("покажи мои заметки", ignoreCase = true)
        ) return NotesCommand.ListAll

        matchPayload(command, "запиши")?.let { return NotesCommand.Save(it) }
        matchPayload(command, "найди заметку")?.let { return NotesCommand.Search(it) }
        matchPayload(command, "удали заметку")?.let { return NotesCommand.Delete(it) }
        return null
    }

    private fun matchPayload(input: String, prefix: String): String? {
        if (!input.startsWith(prefix, ignoreCase = true)) return null
        if (input.length <= prefix.length || !input[prefix.length].isWhitespace()) return null
        return input.substring(prefix.length).trim().takeIf { it.isNotBlank() }
    }
}
