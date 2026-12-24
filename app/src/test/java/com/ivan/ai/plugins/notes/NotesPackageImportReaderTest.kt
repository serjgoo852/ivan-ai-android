package com.ivan.ai.plugins.notes

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NotesPackageImportReaderTest {
    private val validPackage = NotesPackage.fromNotes(emptyList()).toJson().toByteArray(Charsets.UTF_8)

    @Test
    fun acceptsJsonPackageAndGenericMimeOnlyWithJsonExtension() {
        val parsed = NotesPackageImportReader.parse(
            ByteArrayInputStream(validPackage), "application/octet-stream", "ivan-notes.JSON"
        )
        assertEquals(NotesPackage.PLUGIN_ID, parsed.plugin.id)
        assertTrue(parsed.notes.isEmpty())
    }

    @Test
    fun rejectsPdfByMimeExtensionAndMagicHeaderBeforeJsonParsing() {
        assertRejected("%PDF-1.4\n".toByteArray(), "application/pdf", "document.pdf", "PDF")
        assertRejected("%PDF-1.4\n".toByteArray(), "application/json", "misnamed.json", "PDF")
        assertRejected("%PDF-1.4\n".toByteArray(), "application/octet-stream", "document.pdf", "PDF")
    }

    @Test
    fun detectsPdfSignatureEvenWhenSafStreamsOneByteAtATime() {
        val pdf = "%PDF-1.4\\n".toByteArray()
        val fragmented = object : ByteArrayInputStream(pdf) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 1))
        }
        try {
            NotesPackageImportReader.parse(fragmented, "application/octet-stream", "scan.json")
            fail("Expected PDF rejection")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("PDF"))
        }
    }

    @Test
    fun rejectsBinaryAndEmptyFilesWithReadableErrors() {
        assertRejected(byteArrayOf(), "application/json", "empty.json", "пустой")
        assertRejected(byteArrayOf(0x50, 0x4b, 0x03, 0x04), "application/octet-stream", "archive.json", "бинар")
        assertRejected("plain text".toByteArray(), "text/plain", "notes.txt", "JSON")
    }

    @Test
    fun rejectsOversizedInputBeforeAccumulatingAnUnboundedString() {
        val bytes = ByteArray(NotesPackage.MAX_PACKAGE_BYTES + 64 * 1024) { ' '.code.toByte() }
        bytes[0] = '{'.code.toByte()
        val tracked = CountingInputStream(bytes)
        try {
            NotesPackageImportReader.parse(tracked, "application/json", "large.json")
            fail("Expected size limit rejection")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("512 КиБ"))
            assertTrue(tracked.bytesRead <= NotesPackage.MAX_PACKAGE_BYTES + 8192)
        }
    }

    @Test
    fun rejectsMalformedUtf8WithReadableJsonError() {
        val invalidUtf8 = validPackage + byteArrayOf(0xC3.toByte(), 0x28)
        try {
            NotesPackageImportReader.parse(ByteArrayInputStream(invalidUtf8), "application/json", "ivan-notes.json")
            fail("Expected invalid UTF-8 rejection")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("UTF-8", ignoreCase = true) ||
                error.message.orEmpty().contains("корректным JSON", ignoreCase = true))
        }
    }

    @Test
    fun rejectsNonJsonMimeEvenWhenFilenameLooksLikeJson() {
        assertRejected(validPackage, "image/jpeg", "ivan-notes.json", "Неподдерживаемый")
    }

    private fun assertRejected(bytes: ByteArray, mime: String, name: String, messagePart: String) {
        try {
            NotesPackageImportReader.parse(ByteArrayInputStream(bytes), mime, name)
            fail("Expected import rejection for $name")
        } catch (error: IllegalArgumentException) {
            assertTrue("Unexpected message: ${error.message}", error.message.orEmpty().contains(messagePart, ignoreCase = true))
        }
    }

    private class CountingInputStream(private val bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var bytesRead = 0
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return super.read(buffer, offset, length).also { if (it > 0) bytesRead += it }
        }

        override fun read(): Int = super.read().also { if (it >= 0) bytesRead++ }
    }
}
