package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesCommandParserTest {
    @Test fun parsesSaveTextWithoutChangingItsContent() {
        assertEquals(NotesCommand.Save("Купить молоко и хлеб"), NotesCommandParser.parse("запиши Купить молоко и хлеб"))
    }

    @Test fun stripsNoteNounAfterSaveVerb() {
        assertEquals(NotesCommand.Save("Купить батарейки для пульта"), NotesCommandParser.parse("запиши заметку Купить батарейки для пульта"))
        assertEquals(NotesCommand.Save("Купить батарейки для пульта"), NotesCommandParser.parse("ЗАПИШИ ЗАМЕТКА: Купить батарейки для пульта"))
    }

    @Test fun parsesSearchCommandCaseInsensitively() {
        assertEquals(NotesCommand.Search("встреча"), NotesCommandParser.parse("НАЙДИ ЗАМЕТКУ встреча"))
    }

    @Test fun parsesCompoundSearchAndListCommand() {
        assertEquals(
            listOf(NotesCommand.Search("батарейки"), NotesCommand.ListAll),
            NotesCommandParser.parseSequence("найди батарейки и покажи заметки")
        )
    }

    @Test fun parsesCompoundCommandsWithExplicitSearchPrefix() {
        assertEquals(
            listOf(NotesCommand.Search("встреча"), NotesCommand.ListAll),
            NotesCommandParser.parseSequence("найди заметку встреча и покажи заметки")
        )
    }

    @Test fun parsesListCommandAndAssistantPrefix() {
        assertEquals(NotesCommand.ListAll, NotesCommandParser.parse("Иван, покажи заметки"))
    }

    @Test fun parsesDeleteByIdOrTitleTarget() {
        assertEquals(NotesCommand.Delete("note-123"), NotesCommandParser.parse("удали заметку note-123"))
    }

    @Test fun leavesOrdinaryPromptsUntouched() {
        assertNull(NotesCommandParser.parse("Расскажи о Владивостоке"))
        assertNull(NotesCommandParser.parse("найди в интернете погоду"))
        assertNull(NotesCommandParser.parse("запиши"))
        assertEquals(emptyList<NotesCommand>(), NotesCommandParser.parseSequence("найди в интернете погоду"))
    }
}
