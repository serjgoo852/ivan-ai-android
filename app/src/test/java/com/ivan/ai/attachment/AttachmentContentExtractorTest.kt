package com.ivan.ai.attachment

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentContentExtractorTest {

    @Test
    fun recognizesImageFormatsForOfflinePreprocessing() {
        assertTrue(AttachmentContentExtractor.requiresPreprocessing("photo.jpg", "image/jpeg"))
        assertTrue(AttachmentContentExtractor.requiresPreprocessing("scan.png", "image/png"))
        assertTrue(AttachmentContentExtractor.requiresPreprocessing("camera-image", "image/webp"))
    }

    @Test
    fun recognizesPdfAndDocxForOfflinePreprocessing() {
        assertTrue(AttachmentContentExtractor.requiresPreprocessing("report.pdf", "application/pdf"))
        assertTrue(
            AttachmentContentExtractor.requiresPreprocessing(
                "letter.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            )
        )
    }

    @Test
    fun leavesExistingPlainTextImportPathUnchanged() {
        assertFalse(AttachmentContentExtractor.requiresPreprocessing("notes.txt", "text/plain"))
        assertFalse(AttachmentContentExtractor.requiresPreprocessing("data.csv", "text/csv"))
    }

    @Test
    fun doesNotClaimUnsupportedLegacyOfficeFormats() {
        assertFalse(AttachmentContentExtractor.requiresPreprocessing("old-report.doc", "application/msword"))
        assertFalse(AttachmentContentExtractor.requiresPreprocessing("book.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
    }
}
