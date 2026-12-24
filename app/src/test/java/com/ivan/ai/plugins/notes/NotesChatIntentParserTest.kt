package com.ivan.ai.plugins.notes

import org.junit.Assert.*
import org.junit.Test

class NotesChatIntentParserTest {
    @Test fun navigationAliasesAndSaveIntents() {
        assertEquals(NotesChatIntent.Open, NotesChatIntentParser.parse("Иван, открой заметки"))
        assertEquals(NotesChatIntent.Close, NotesChatIntentParser.parse("закрой заметку"))
        assertEquals(NotesChatIntent.Open, NotesChatIntentParser.parse("Иван, включи заметки!"))
        assertEquals(NotesChatIntent.Close, NotesChatIntentParser.parse("выключи заметки"))
    }

    @Test fun spokenSearchAndListCommandsAreParsedForNotesScreen() {
        assertEquals(NotesChatIntent.Search("купить хлеб"), NotesChatIntentParser.parse("Иван, найди заметку купить хлеб"))
        assertEquals(NotesChatIntent.ListAll, NotesChatIntentParser.parse("покажи мои заметки"))
    }
    @Test fun deleteIntentIsParsedWithoutCapturingOrdinaryQuestions() {
        assertEquals(NotesChatIntent.Delete("покупки"), NotesChatIntentParser.parse("Иван, удали заметку покупки"))
        assertNull(NotesChatIntentParser.parse("как удалить заметку в телефоне"))
    }

    @Test fun saveDoesNotBecomeNavigation() {
        assertEquals(NotesChatIntent.Save("купить хлеб"), NotesChatIntentParser.parse("Иван, запиши заметку купить хлеб"))
        assertEquals(NotesChatIntent.Save("позвонить завтра"), NotesChatIntentParser.parse("заметка: позвонить завтра"))
        assertEquals(NotesChatIntent.Save("купить хлеб"), NotesChatIntentParser.parse("создай заметку: купить хлеб"))
        assertNull(NotesChatIntentParser.parse("как открыть заметки в телефоне"))
        assertNull(NotesChatIntentParser.parse("открой заметки и расскажи о погоде"))
    }
}
