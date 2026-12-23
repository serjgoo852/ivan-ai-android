package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesJsonCodecTest {
    @Test fun ivanNotesFileRoundTripsReminderAtAndLegacyRows() {
        val withReminder = NoteRecord("a", "Напомнить", "Позвонить", 1L, 2L, reminderAt = 456789L)
        val encoded = NotesJsonCodec.encode(listOf(withReminder))
        assertEquals(456789L, NotesJsonCodec.decode(encoded).single().reminderAt)

        val legacy = """[{"id":"old","title":"Старая","text":"Без напоминания","createdAt":1,"updatedAt":1}]"""
        assertNull(NotesJsonCodec.decode(legacy).single().reminderAt)
    }

    @Test fun editingAndClearingReminderIsPersisted() {
        val original = NoteRecord("a", "Встреча", "В 10", 1L, 1L, reminderAt = 1000L)
        val edited = original.copy(text = "В 11", reminderAt = 2000L)
        assertEquals(2000L, NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(edited))).single().reminderAt)
        val cleared = edited.copy(reminderAt = null)
        assertNull(NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(cleared))).single().reminderAt)
    }
}
