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

    @Test fun attachmentsRoundTripAndLegacyNotesDefaultToNoAttachments() {
        val attachment = NoteAttachment("att-1", "att-1_photo.jpg", "photo.jpg", "image/jpeg", 1234L)
        val note = NoteRecord("note-1", "Фото", "Описание", 1L, 2L, attachments = listOf(attachment))
        val decoded = NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(note))).single()
        assertEquals(listOf(attachment), decoded.attachments)

        val legacy = """[{"id":"old","title":"Старая","text":"Без вложений","createdAt":1,"updatedAt":1}]"""
        assertEquals(emptyList<NoteAttachment>(), NotesJsonCodec.decode(legacy).single().attachments)
    }

    @Test fun attachmentDeletionRemovesOnlySelectedItemAndSerializationKeepsTheRest() {
        val first = NoteAttachment("a", "a_file.pdf", "a.pdf", "application/pdf", 100L)
        val second = NoteAttachment("b", "b_image.png", "b.png", "image/png", 200L)
        val note = NoteRecord("n", "title", "text", 1L, 2L, attachments = listOf(first, second))
        val (updated, removed) = detachNoteAttachment(note, "a")
        assertEquals(first, removed)
        assertEquals(listOf(second), updated.attachments)
        assertEquals(listOf(second), NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(updated))).single().attachments)
    }

    @Test fun removingAttachmentFromRecordCannotBeReintroducedByCodec() {
        val first = NoteAttachment("a", "a_file.pdf", "a.pdf", "application/pdf", 100L)
        val second = NoteAttachment("b", "b_image.png", "b.png", "image/png", 200L)
        val edited = NoteRecord("n", "title", "text", 1L, 2L, attachments = listOf(first, second))
            .copy(attachments = listOf(second))
        assertEquals(listOf(second), NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(edited))).single().attachments)
    }

    @Test fun editingAndClearingReminderIsPersisted() {
        val original = NoteRecord("a", "Встреча", "В 10", 1L, 1L, reminderAt = 1000L)
        val edited = original.copy(text = "В 11", reminderAt = 2000L)
        assertEquals(2000L, NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(edited))).single().reminderAt)
        val cleared = edited.copy(reminderAt = null)
        assertNull(NotesJsonCodec.decode(NotesJsonCodec.encode(listOf(cleared))).single().reminderAt)
    }
    @Test fun reopeningNotesListKeepsEveryPersistedRecordAndOrder() {
        val older = NoteRecord("older", "Старая", "Сохранённая запись", 1L, 10L)
        val newer = NoteRecord("newer", "Новая", "Ещё одна запись", 2L, 20L, pinned = true)
        val persisted = NotesJsonCodec.encode(listOf(newer, older))
        val reopened = NotesJsonCodec.decode(persisted)
        assertEquals(listOf("newer", "older"), reopened.map { it.id })
        assertEquals("Сохранённая запись", reopened.last().text)
    }

}
