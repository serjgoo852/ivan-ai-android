package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesNavigationCommandParserTest {
    @Test
    fun recognizesEveryRequestedVerbWithSingularAndPluralNouns() {
        val openVerbs = listOf("открой", "открыть", "включи", "включить")
        val closeVerbs = listOf("закрой", "закрыть", "выключи", "выключить")
        val nouns = listOf("заметку", "заметки")

        openVerbs.forEach { verb ->
            nouns.forEach { noun ->
                assertEquals("$verb $noun", NotesNavigationCommand.OPEN,
                    NotesNavigationCommandParser.parse("$verb $noun"))
            }
        }
        closeVerbs.forEach { verb ->
            nouns.forEach { noun ->
                assertEquals("$verb $noun", NotesNavigationCommand.CLOSE,
                    NotesNavigationCommandParser.parse("$verb $noun"))
            }
        }
    }

    @Test
    fun recognizesAdditionalNavigationVerbs() {
        listOf("запусти", "запустить", "покажи", "показать", "разверни").forEach {
            assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("$it заметки"))
        }
        listOf("скрой", "спрячь", "сверни").forEach {
            assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("$it заметку"))
        }
    }

    @Test
    fun normalizesCaseYoAndPunctuationForVoiceTranscripts() {
        assertEquals(NotesNavigationCommand.OPEN,
            NotesNavigationCommandParser.parse("ИВАН, ВКЛЮЧИ ЗАМЁТКИ!"))
        assertEquals(NotesNavigationCommand.CLOSE,
            NotesNavigationCommandParser.parse("ВЫКЛЮЧИТЬ ЗАМЕТКУ."))
    }

    @Test
    fun rejectsMixedOrExtendedPhrases() {
        assertNull(NotesNavigationCommandParser.parse("открой заметки и найди встречу"))
        assertNull(NotesNavigationCommandParser.parse("открой заметку о Владивостоке"))
        assertNull(NotesNavigationCommandParser.parse("открой и закрой заметки"))
        assertNull(NotesNavigationCommandParser.parse("запиши заметку купить молоко"))
    }
}
