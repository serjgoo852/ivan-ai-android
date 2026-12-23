package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesJsonCodecAttachmentTest {
    @Test
    fun decodesLegacyNotesWithoutAttachments() {
        val legacy = """[{"id":"legacy-1","title":"Old note","text":"Body","createdAt":10,"updatedAt":11,"pinned":false,"reminderAt":null}]"""
        val note = NotesJsonCodec.decode(legacy).single()
        assertTrue(note.attachments.isEmpty())
        assertEquals("Old note", note.title)
    }

    @Test
    fun roundTripsAttachmentMetadataSeparatelyFromBinaryData() {
        val attachment = NoteAttachment(
            id = "file-123",
            name = "screen-shot.png",
            mimeType = "image/png",
            size = 4096L,
            relativePath = "notes_attachments/file-123.png",
            addedAt = 11L
        )
        val note = NoteRecord("note-1", "Photo", "See attached", 10L, 12L, attachments = listOf(attachment))
        val json = NotesJsonCodec.encode(listOf(note))
        assertEquals(listOf(attachment), NotesJsonCodec.decode(json).single().attachments)
        assertTrue(!json.contains("base64"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAttachmentPathTraversal() {
        val invalid = """[{"id":"note-1","title":"Bad","text":"Body","createdAt":1,"updatedAt":1,"attachments":[{"id":"file-1","name":"bad.txt","mimeType":"text/plain","size":1,"relativePath":"notes_attachments/../secret.txt","addedAt":1}]}]"""
        NotesJsonCodec.decode(invalid)
    }

    @Test
    fun packageMergeKeepsLocalAttachmentMetadataWhenImportedJsonHasNone() {
        val localAttachment = NoteAttachment(
            "local-123", "local.pdf", "application/pdf", 100L,
            "notes_attachments/local-123.pdf", 20L
        )
        val existing = NoteRecord("note-1", "Before", "Body", 1L, 2L, attachments = listOf(localAttachment))
        val imported = NoteRecord("note-1", "After", "Updated body", 1L, 3L)
        val merged = mergeNotesById(listOf(existing), listOf(imported)).single()
        assertEquals("After", merged.title)
        assertEquals(listOf(localAttachment), merged.attachments)
    }
}
