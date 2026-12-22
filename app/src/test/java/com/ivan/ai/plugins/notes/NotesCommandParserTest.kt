package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesCommandParserTest {
    @Test fun parsesSaveTextWithoutChangingItsContent() {
        assertEquals(NotesCommand.Save("Купить молоко и хлеб"), NotesCommandParser.parse("запиши Купить молоко и хлеб"))
    }

    @Test fun parsesSearchCommand() {
        assertEquals(NotesCommand.Search("встреча"), NotesCommandParser.parse("найди заметку встреча"))
    }

    @Test fun parsesListCommandAndAssistantPrefix() {
        assertEquals(NotesCommand.ListAll, NotesCommandParser.parse("Иван, покажи заметки"))
    }

    @Test fun parsesDeleteByIdOrTitleTarget() {
        assertEquals(NotesCommand.Delete("note-123"), NotesCommandParser.parse("удали заметку note-123"))
    }

    @Test fun leavesOrdinaryPromptsUntouched() {
        assertNull(NotesCommandParser.parse("Расскажи о Владивостоке"))
        assertNull(NotesCommandParser.parse("запиши"))
    }
}
