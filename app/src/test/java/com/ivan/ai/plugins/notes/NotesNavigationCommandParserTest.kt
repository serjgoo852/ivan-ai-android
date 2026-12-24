package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesNavigationCommandParserTest {
    @Test
    fun recognizesOpenAndCloseVariants() {
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("открой заметки"))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Открой заметку!"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("закрой заметки"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("Закрой заметку."))
    }

    @Test
    fun recognizesAssistantPrefixAndWhitespace() {
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Иван, открой   заметки"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("иван закрой заметку"))
    }

    @Test
    fun handlesSpeechPunctuationAndAssistantPrefixVariants() {
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Иван: открой заметки!"))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("  ОТКРОЙ   ЗАМЕТКУ.  "))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("Иван — закрой заметки?"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("иван закрой   заметку"))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Иван; открой заметки —"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("  Иван – закрой заметку!  "))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("Открой заметки..."))
        assertEquals(NotesNavigationCommand.OPEN, NotesNavigationCommandParser.parse("открой заметки открой заметки"))
        assertEquals(NotesNavigationCommand.CLOSE, NotesNavigationCommandParser.parse("закрой заметку закрой заметку"))
    }

    @Test
    fun doesNotConsumeNoteCreationOrOrdinaryPhrases() {
        assertNull(NotesNavigationCommandParser.parse("запиши заметку купить молоко"))
        assertNull(NotesNavigationCommandParser.parse("создай заметку позвонить врачу"))
        assertNull(NotesNavigationCommandParser.parse("открой заметку о Владивостоке"))
        assertNull(NotesNavigationCommandParser.parse("закрой заметку после прочтения"))
        assertNull(NotesNavigationCommandParser.parse("открой заметки и найди встречу"))
        assertNull(NotesNavigationCommandParser.parse("открой заметки открой заметку"))
        assertNull(NotesNavigationCommandParser.parse("Иван, пожалуйста, открой заметки"))
    }
}
