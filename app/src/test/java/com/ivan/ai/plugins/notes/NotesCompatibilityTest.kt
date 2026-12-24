package com.ivan.ai.plugins.notes

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class NotesCompatibilityTest {
    @Test fun acceptsUtf8BomAndMultibyteNoteText() {
        val json = """{"plugin":{"id":"ivan.plugin.notes"},"notes":[{"id":"n1","title":"Встреча","text":"Привет, мир","createdAt":1,"updatedAt":1}]}"""
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + json.toByteArray(Charsets.UTF_8)
        val pack = NotesPackage.parse(bytes.inputStream())
        assertEquals("Привет, мир", pack.notes.single().text)
    }

    @Test fun acceptsPackageLargerThanLegacy512KiBLimit() {
        val longText = "я".repeat(10_000)
        val notes = (0 until 30).joinToString(",") { index ->
            """{"id":"n$index","title":"Большая","text":"$longText","createdAt":1,"updatedAt":1}"""
        }
        val json = """{"plugin":{"id":"ivan.plugin.notes"},"notes":[$notes]}"""
        assertTrue(json.toByteArray(Charsets.UTF_8).size > 512 * 1024)
        assertEquals(30, NotesPackage.parse(json).notes.size)
    }

    @Test fun reportsActualSizeWhenPackageExceedsNewLimit() {
        val bytes = ByteArray(NotesPackage.MAX_PACKAGE_BYTES + 1)
        val error = runCatching { NotesPackage.parse(bytes.inputStream()) }.exceptionOrNull()
        assertTrue(error?.message?.contains("5 МиБ") == true)
        assertTrue(error?.message?.contains("занимает") == true)
    }

    @Test fun rejectsTruncatedUtf8WithRussianMessageInsteadOfDecoderInternals() {
        val malformed = byteArrayOf(0x7B, 0x22, 0x78, 0x22, 0x3A, 0x22, 0xC3.toByte())
        val error = runCatching { NotesPackage.parse(malformed.inputStream()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message?.contains("кодиров") == true)
        assertFalse(error?.message?.contains("Input length") == true)
    }

    @Test fun rejectsMalformedJsonWithRussianMessage() {
        val error = runCatching { NotesPackage.parse("{".byteInputStream()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message?.contains("корректным JSON") == true)
    }

    @Test fun rejectsBrokenPackageStructureWithRussianMessageInsteadOfJsonInternals() {
        val malformedPackages = listOf(
            """{"notes":[]}""",
            """{"plugin":{},"notes":[]}""",
            """{"plugin":{"id":"ivan.plugin.notes"},"notes":[{"text":"Без ID"}]}"""
        )
        malformedPackages.forEach { json ->
            val error = runCatching { NotesPackage.parse(json.byteInputStream()) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(error?.message?.contains("Структура JSON-файла заметок") == true)
            assertFalse(error?.message?.contains("Input length") == true)
        }
    }

    @Test fun rejectsEmptyJsonFileWithRussianMessage() {
        val error = runCatching { NotesPackage.parse(ByteArray(0).inputStream()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message?.contains("пуст") == true)
    }

    @Test fun reportsUnreadableInputStreamWithRussianMessage() {
        val broken = object : java.io.InputStream() {
            override fun read(): Int = throw java.io.IOException("private provider error")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                throw java.io.IOException("private provider error")
        }
        val error = runCatching { NotesPackage.parse(broken) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message?.contains("Не удалось прочитать") == true)
        assertFalse(error?.message?.contains("private provider error") == true)
    }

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
