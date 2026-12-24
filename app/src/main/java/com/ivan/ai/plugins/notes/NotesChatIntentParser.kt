package com.ivan.ai.plugins.notes

/** Explicit Notes commands only; ordinary dictation must remain ordinary chat. */
sealed class NotesChatIntent {
    object Open : NotesChatIntent()
    object Close : NotesChatIntent()
    object Enable : NotesChatIntent()
    object Disable : NotesChatIntent()
    data class Save(val text: String) : NotesChatIntent()
    data class Search(val query: String) : NotesChatIntent()
    object ListAll : NotesChatIntent()
}

object NotesChatIntentParser {
    private val save = Regex(
        """^(?:(?:запиши|создай|добавь)\s+заметку|заметка)\s*(?:[:—-]\s*|\s+)(.+)$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    fun parse(input: String): NotesChatIntent? {
        val normalized = NotesNavigationCommandParser.normalize(input)
        val words = normalized.split(Regex("\\s+")).filterNot { it in setOf("иван", "эй", "ну", "пожалуйста") }
        if (words.size == 2 && words[1] in setOf("заметки", "заметку")) {
            when (words[0]) {
                "включи", "включить" -> return NotesChatIntent.Enable
                "выключи", "выключить" -> return NotesChatIntent.Disable
            }
        }
        when (NotesNavigationCommandParser.parse(input)) {
            NotesNavigationCommand.OPEN -> return NotesChatIntent.Open
            NotesNavigationCommand.CLOSE -> return NotesChatIntent.Close
            null -> Unit
        }
        val clean = input.trim().replace(Regex("""^(?:эй\s+)?иван[\s,.:!—-]+""", RegexOption.IGNORE_CASE), "").trim()
        if (clean.equals("запиши заметку", true) || clean.equals("создай заметку", true) ||
            clean.equals("добавь заметку", true) || clean.equals("заметка", true)) return null
        save.matchEntire(clean)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }?.let {
            return NotesChatIntent.Save(it)
        }
        return when (val cmd = NotesCommandParser.parse(clean)) {
            is NotesCommand.Save -> NotesChatIntent.Save(cmd.text)
            is NotesCommand.Search -> NotesChatIntent.Search(cmd.query)
            NotesCommand.ListAll -> NotesChatIntent.ListAll
            else -> null
        }
    }
}
