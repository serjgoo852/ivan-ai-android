package com.ivan.ai.plugins.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class NotesDeduplicationTest {
    @Test fun importedRecordsReplaceSameIdAndKeepDistinctIds() {
        val old = NoteRecord("a", "Старая", "старый текст", 1L, 1L)
        val other = NoteRecord("b", "Другая", "текст", 2L, 2L)
        val replacement = NoteRecord("a", "Новая", "новый текст", 1L, 3L)

        val merged = mergeNotesById(listOf(old, other), listOf(replacement))

        assertEquals(2, merged.size)
        assertEquals("новый текст", merged.first { it.id == "a" }.text)
    }
}
