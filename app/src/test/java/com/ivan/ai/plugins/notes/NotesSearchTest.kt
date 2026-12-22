package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesSearchTest {
    private val notes = listOf(
        NoteRecord("1", "Покупки", "Купить батарейки для пульта", 1L, 1L, "Дом"),
        NoteRecord("2", "Работа", "Позвонить клиенту", 2L, 2L, "Покупки"),
        NoteRecord("3", "Встреча", "Обсудить проект", 3L, 3L, "Работа")
    )

    @Test fun searchIsCaseInsensitiveAcrossTitleTextAndTag() {
        assertEquals(listOf("1"), searchNotes(notes, "ПОКУПКИ").filter { it.title == "Покупки" }.map { it.id })
        assertEquals(listOf("1"), searchNotes(notes, "БАТАРЕЙКИ").map { it.id })
        assertEquals(listOf("2"), searchNotes(notes, "пОкУпКи").filter { it.tag == "Покупки" }.map { it.id })
    }

    @Test fun exactTitleMatchTakesPriorityOverTagMatches() {
        val matches = exactNotesByTitleOrTag(notes, "покупки")
        assertEquals(listOf("1"), matches.map { it.id })
    }

    @Test fun exactTagMatchReturnsEveryNoteWithThatTag() {
        assertEquals(listOf("2"), exactNotesByTitleOrTag(notes, "ПОКУПКИ").filter { it.tag == "Покупки" }.map { it.id })
        assertTrue(exactNotesByTitleOrTag(notes, "unknown").isEmpty())
    }

    @Test fun notesPackageRoundTripsTagsAndAcceptsLegacyNotesWithoutTag() {
        val json = NotesPackage.fromNotes(notes).toJson()
        val restored = NotesPackage.parse(json)
        assertEquals("Дом", restored.notes.first { it.id == "1" }.tag)

        val legacy = """{"plugin":{"id":"ivan.plugin.notes","version":"1.0.0"},"notes":[{"id":"old","title":"Старая","text":"Текст"}]}"""
        assertEquals("", NotesPackage.parse(legacy).notes.single().tag)
    }
}
