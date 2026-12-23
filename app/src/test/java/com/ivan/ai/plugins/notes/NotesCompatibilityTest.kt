package com.ivan.ai.plugins.notes

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class NotesCompatibilityTest {
    @Test fun oldPackageDefaultsAndRoundTrip() {
        val old = """{"plugin":{"id":"ivan.plugin.notes"},"notes":[{"id":"a","text":"Old","createdAt":1,"updatedAt":2}]}"""
        val note = NotesPackage.parse(old).notes.single()
        assertFalse(note.pinned)
        assertNull(note.reminderAt)
        val changed = note.copy(pinned = true, reminderAt = 123456789L)
        val json = NotesPackage.fromNotes(listOf(changed)).toJson()
        val parsed = NotesPackage.parse(json).notes.single()
        assertTrue(parsed.pinned)
        assertEquals(123456789L, parsed.reminderAt)
        assertTrue(JSONObject(json).getJSONArray("notes").getJSONObject(0).getBoolean("pinned"))
    }

    @Test fun ivanNotesJsonPersistsNewAndEditedReminderTimes() {
        val first = NoteRecord("note-reminder", "Стрижка", "Завтра к часу", 10L, 10L, reminderAt = 123456789L)
        val savedJson = NotesJsonCodec.encode(listOf(first))
        val saved = NotesJsonCodec.decode(savedJson).single()
        assertEquals(123456789L, saved.reminderAt)

        val editedJson = NotesJsonCodec.encode(listOf(saved.copy(text = "Завтра к двум", reminderAt = 987654321L)))
        val edited = NotesJsonCodec.decode(editedJson).single()
        assertEquals("Завтра к двум", edited.text)
        assertEquals(987654321L, edited.reminderAt)

        val removed = NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(edited.copy(reminderAt = null)))).single()
        assertNull(removed.reminderAt)
    }

    @Test fun pinnedFirstAndMergeById() {
        val a = NoteRecord("a", "A", "A", 1, 10)
        val b = NoteRecord("b", "B", "B", 1, 2, pinned = true)
        val result = mergeNotesById(listOf(a, b), listOf(a.copy(text = "updated")))
        assertEquals(listOf("b", "a"), result.map { it.id })
        assertEquals("updated", result.last().text)
    }
}
