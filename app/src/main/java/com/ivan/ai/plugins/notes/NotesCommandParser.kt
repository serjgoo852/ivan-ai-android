package com.ivan.ai.plugins.notes

sealed class NotesCommand {
    data class Save(val text: String) : NotesCommand()
    data class Search(val query: String) : NotesCommand()
    object ListAll : NotesCommand()
    data class Delete(val target: String) : NotesCommand()
}

/** Parses explicit Notes commands and compound sequences without stealing ordinary chat. */
object NotesCommandParser {
    private val commandStart = Regex(
        "(?i)\\s+и\\s+(?=(?:запиши|найди\\s+заметку|покажи\\s+(?:мои\\s+)?заметки|удали\\s+заметку)(?=\\s|$))"
    )

    fun parse(input: String): NotesCommand? {
        val command = normalize(input)
        val listCommand = command.trimEnd('.', '!', '?').trim()
        if (listCommand.equals("покажи заметки", ignoreCase = true) ||
            listCommand.equals("покажи мои заметки", ignoreCase = true)
        ) return NotesCommand.ListAll

        matchPayload(command, "запиши")?.let { raw ->
            val text = raw.replace(Regex("^(?:заметку|заметка)(?=\\s|[:,—-])\\s*[:,—-]?\\s*", RegexOption.IGNORE_CASE), "").trim()
            return text.takeIf { it.isNotBlank() }?.let(NotesCommand::Save)
        }
        matchPayload(command, "найди заметку")?.let { return NotesCommand.Search(it) }
        matchPayload(command, "удали заметку")?.let { return NotesCommand.Delete(it) }
        return null
    }

    /**
     * Supports sequences such as "найди X и покажи заметки".
     * A bare "найди X" is treated as a Notes search only inside a recognized
     * compound Notes command, so ordinary "найди в интернете..." stays with the LLM/web path.
     */
    fun parseSequence(input: String): List<NotesCommand> {
        val normalized = normalize(input)
        val parts = commandStart.split(normalized).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size <= 1) return listOfNotNull(parse(normalized))

        return parts.mapIndexedNotNull { index, part ->
            parse(part) ?: if (index == 0) {
                matchPayload(part, "найди")?.let { NotesCommand.Search(it) }
            } else null
        }.takeIf { it.size == parts.size }.orEmpty()
    }

    private fun normalize(input: String): String =
        input.trim().replace(Regex("^иван[, ]+", RegexOption.IGNORE_CASE), "").trim()

    private fun matchPayload(input: String, prefix: String): String? {
        if (!input.startsWith(prefix, ignoreCase = true)) return null
        if (input.length <= prefix.length || !input[prefix.length].isWhitespace()) return null
        return input.substring(prefix.length).trim().takeIf { it.isNotBlank() }
    }
}
