package com.ivan.ai.plugins.notes

sealed class NotesCommand {
    object OpenUi : NotesCommand()
    object CloseUi : NotesCommand()
    data class Save(val text: String) : NotesCommand()
    data class Search(val query: String) : NotesCommand()
    object ListAll : NotesCommand()
    data class Delete(val target: String) : NotesCommand()
}

/** Interprets a bounded declarative rule set; imported package data is never executed as code. */
object NotesCommandParser {
    fun parse(input: String): NotesCommand? = parse(input, NotesCommandConfig())

    fun parse(input: String, config: NotesCommandConfig): NotesCommand? =
        parseSingle(normalize(input), config)

    fun parseSequence(input: String): List<NotesCommand> = parseSequence(input, NotesCommandConfig())

    fun parseSequence(input: String, config: NotesCommandConfig): List<NotesCommand> {
        val commandStarts = (config.rules.mapNotNull { rule ->
            rule.prefix.takeIf { it.isNotBlank() } ?: rule.exact.takeIf { it.isNotBlank() }
        } + config.bareSearchPrefix).distinct()
        val startPattern = commandStarts.joinToString("|") { Regex.escape(it) }
        val separator = Regex(
            "(?i)\\s+${Regex.escape(config.sequenceSeparator)}\\s+(?=(?:$startPattern)(?=\\s|$))"
        )
        val parts = separator.split(normalize(input)).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isEmpty()) return emptyList()
        if (parts.size == 1) return listOfNotNull(parseSingle(parts.single(), config))

        val parsed = parts.mapIndexed { index, part ->
            parseSingle(part, config) ?: if (index == 0) {
                matchPayload(part, config.bareSearchPrefix)?.let(NotesCommand::Search)
            } else null
        }
        return if (parsed.all { it != null }) parsed.filterNotNull() else emptyList()
    }

    private fun parseSingle(input: String, config: NotesCommandConfig): NotesCommand? {
        val command = input.trim().trimEnd('.', '!', '?').trim()
        when (command.lowercase(java.util.Locale.ROOT)) {
            "открой заметки", "открой заметку", "открой мои заметки" -> return NotesCommand.OpenUi
            "закрой заметки", "закрой заметку", "закрой мои заметки" -> return NotesCommand.CloseUi
        }
        for (rule in config.rules) {
            if (rule.exact.isNotBlank() && command.equals(rule.exact, ignoreCase = true)) {
                return commandFor(rule.action, "")
            }
            if (rule.prefix.isNotBlank()) {
                val raw = matchPayload(command, rule.prefix) ?: continue
                val payload = if (rule.stripLeading.isEmpty()) raw else {
                    val leading = rule.stripLeading.firstOrNull { word ->
                        raw.startsWith(word, ignoreCase = true) &&
                            (raw.length == word.length || raw[word.length].isWhitespace() ||
                                raw[word.length] in charArrayOf(':', ',', '—', '-'))
                    }
                    if (leading == null) raw else raw.substring(leading.length)
                        .trimStart().trimStart(':', ',', '—', '-').trim()
                }
                return commandFor(rule.action, payload)
            }
        }
        return null
    }

    private fun commandFor(action: String, payload: String): NotesCommand? = when (action) {
        "save" -> payload.takeIf { it.isNotBlank() }?.let(NotesCommand::Save)
        "search" -> payload.takeIf { it.isNotBlank() }?.let(NotesCommand::Search)
        "list" -> if (payload.isBlank()) NotesCommand.ListAll else null
        "delete" -> payload.takeIf { it.isNotBlank() }?.let(NotesCommand::Delete)
        else -> null
    }

    private fun normalize(input: String): String =
        input.trim().replace(Regex("^иван[, ]+", RegexOption.IGNORE_CASE), "").trim()

    private fun matchPayload(input: String, prefix: String): String? {
        if (!input.startsWith(prefix, ignoreCase = true) || input.length <= prefix.length) return null
        val separator = input[prefix.length]
        if (!separator.isWhitespace() && separator !in charArrayOf(':', ',', '—', '-')) return null
        return input.substring(prefix.length).trimStart().trimStart(':', ',', '—', '-').trim().takeIf { it.isNotBlank() }
    }
}

object NotesCountFormatter {
    fun format(count: Int, language: String = "ru"): String {
        val value = count.coerceAtLeast(0)
        if (language.equals("en", ignoreCase = true)) return if (value == 1) "1 note" else "$value notes"
        val lastTwo = value % 100
        val last = value % 10
        val noun = when {
            lastTwo in 11..14 -> "записей"
            last == 1 -> "запись"
            last in 2..4 -> "записи"
            else -> "записей"
        }
        return "$value $noun"
    }
}
