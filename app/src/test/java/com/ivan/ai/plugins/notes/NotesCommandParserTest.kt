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

    @Test fun savesNaturalRussianPhrasesBeforeModelRouting() {
        assertEquals(NotesCommand.Save("завтра на стрижку к часу"), NotesCommandParser.parse("Запиши завтра на стрижку к часу"))
        assertEquals(NotesCommand.Save("завтра на стрижку к часу"), NotesCommandParser.parse("Запиши заметку завтра на стрижку к часу"))
        assertEquals(NotesCommand.Save("купить батарейки для пульта"), NotesCommandParser.parse("Запиши заметку купить батарейки для пульта"))
    }

    @Test fun supportsAdditionalConversationalSavePhrases() {
        assertEquals(NotesCommand.Save("завтра позвонить врачу"), NotesCommandParser.parse("Сделай запись в заметках завтра позвонить врачу"))
        assertEquals(NotesCommand.Save("купить батарейки"), NotesCommandParser.parse("Добавь заметку купить батарейки"))
        assertEquals(NotesCommand.Save("купить молоко"), NotesCommandParser.parse("Запиши купить молоко"))
    }

    @Test fun supportsAdditionalSaveTriggersAndStripsPrefixes() {
        assertEquals(NotesCommand.Save("позвонить завтра"), NotesCommandParser.parse("Создай заметку позвонить завтра"))
        assertEquals(NotesCommand.Save("позвонить завтра"), NotesCommandParser.parse("Заметка: позвонить завтра"))
        assertEquals(NotesCommand.Save("купить лампу"), NotesCommandParser.parse("заметку купить лампу"))
    }

    @Test fun formatsRussianNoteCountCorrectly() {
        assertEquals("1 запись", NotesCountFormatter.format(1))
        assertEquals("2 записи", NotesCountFormatter.format(2))
        assertEquals("3 записи", NotesCountFormatter.format(3))
        assertEquals("4 записи", NotesCountFormatter.format(4))
        assertEquals("5 записей", NotesCountFormatter.format(5))
        assertEquals("11 записей", NotesCountFormatter.format(11))
        assertEquals("21 запись", NotesCountFormatter.format(21))
        assertEquals("24 записи", NotesCountFormatter.format(24))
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

    @Test fun parsesOnlyExactOpenAndCloseNotesCommands() {
        assertEquals(NotesCommand.OpenUi, NotesCommandParser.parse("открой заметки"))
        assertEquals(NotesCommand.OpenUi, NotesCommandParser.parse("Иван, открой заметку!"))
        assertEquals(NotesCommand.CloseUi, NotesCommandParser.parse("закрой заметки"))
        assertEquals(NotesCommand.CloseUi, NotesCommandParser.parse("закрой заметку."))
        assertNull(NotesCommandParser.parse("открой заметку про встречу"))
        assertNull(NotesCommandParser.parse("закрой заметку про встречу"))
        assertNull(NotesCommandParser.parse("как открыть заметки"))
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
    @Test fun preservesConjunctionInsideSavedNoteText() {
        assertEquals(
            listOf(NotesCommand.Save("Купить молоко и хлеб")),
            NotesCommandParser.parseSequence("запиши Купить молоко и хлеб")
        )
    }

    @Test fun usesRulesLoadedFromPluginPackage() {
        val pack = NotesPackage.parse(
            """{
              "plugin": {
                "id":"ivan.plugin.notes",
                "version":"1.1.0",
                "commandRules":[
                  {"action":"save","prefix":"сохрани","stripLeading":["заметку"]},
                  {"action":"search","prefix":"отыщи"},
                  {"action":"list","exact":"список заметок"},
                  {"action":"delete","prefix":"убери заметку"}
                ],
                "commandSequence":{"separator":"и","bareSearchPrefix":"отыщи"},
                "exactLookup":{"enabled":false}
              },
              "notes":[]
            }"""
        )
        assertEquals(
            listOf(NotesCommand.Search("батарейки"), NotesCommand.ListAll),
            NotesCommandParser.parseSequence("отыщи батарейки и список заметок", pack.plugin.commandConfig)
        )
        assertEquals(
            NotesCommand.Save("купить лампу"),
            NotesCommandParser.parse("сохрани заметку купить лампу", pack.plugin.commandConfig)
        )
        assertEquals(
            NotesCommand.Delete("старая"),
            NotesCommandParser.parse("убери заметку старая", pack.plugin.commandConfig)
        )
        assertEquals(false, pack.plugin.commandConfig.exactLookupEnabled)
    }

    @Test fun rejectsUnknownDeclarativeActions() {
        val invalid = """{"plugin":{"id":"ivan.plugin.notes","commandRules":[{"action":"execute","prefix":"run"}]},"notes":[]}"""
        org.junit.Assert.assertTrue(runCatching { NotesPackage.parse(invalid) }.isFailure)
    }

}
