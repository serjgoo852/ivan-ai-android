package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesNavigationCommandParserTest {
    @Test
    fun recognizesOpenAndCloseNounVariants() {
        listOf("заметку", "заметки", "пометку", "пометки").forEach { noun ->
            assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("открой $noun"))
            assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("закрой $noun"))
        }
    }

    @Test
    fun normalizesCaseYoPunctuationAndAssistantPrefix() {
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("  ИВАН: ОТКРОЙ   ЗАМЕТКУ!!! "))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("Иван — ЗАКРОЙ ПОМЁТКУ?!"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("закрой, заметки."))
    }

    @Test
    fun collapsesOnlyExactDuplicatedVoskPhrase() {
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("открой заметки открой заметки"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("закрой пометку закрой пометку"))
    }

    @Test
    fun doesNotConsumeNoteCreationOrOrdinaryPhrases() {
        assertNull(NotesNavigationCommandParser.parse("запиши заметку купить молоко"))
        assertNull(NotesNavigationCommandParser.parse("создай заметку позвонить врачу"))
        assertNull(NotesNavigationCommandParser.parse("открой заметку о Владивостоке"))
        assertNull(NotesNavigationCommandParser.parse("закрой заметку после прочтения"))
        assertNull(NotesNavigationCommandParser.parse("открой заметки и найди встречу"))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Иван, пожалуйста, открой заметки"))
    }
    @Test
    fun exposesNormalizedTextAndToleratesRepeatedVoskSegmentsAndFillers() {
        val raw = "  ИВАН: ЗАКРОЙ ЗАМЁТКИ! Закрой заметки, пожалуйста. "
        val normalized = NotesNavigationCommandParser.normalize(raw)
        assertEquals("иван закрой заметки закрой заметки пожалуйста", normalized)
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parseNormalized(normalized))
        assertEquals(
            NotesNavigationCommand.CLOSE,
            NotesNavigationCommandParser.parse("закрой закрой заметки закрой заметки")
        )
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("эй Иван, открой пометки"))
    }

    @Test
    fun doesNotConsumeNavigationWordsInsideAnOrdinaryRequest() {
        assertNull(NotesNavigationCommandParser.parse("закрой заметку после прочтения"))
        assertNull(NotesNavigationCommandParser.parse("открой заметки и найди встречу"))
        assertNull(NotesNavigationCommandParser.parse("открой заметку о Владивостоке"))
        assertNull(NotesNavigationCommandParser.parse("открой и закрой заметки"))
    }

}
