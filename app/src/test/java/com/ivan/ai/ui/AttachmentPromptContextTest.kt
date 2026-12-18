package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentPromptContextTest {
    @Test
    fun questionIncludesTextFileContents() {
        val attachment = AttachmentPromptContext.text("notes.txt", "важная строка")
        val prompt = AttachmentPromptContext.combine("Что в файле?", listOf(attachment))

        assertTrue(prompt.contains("Что в файле?"))
        assertTrue(prompt.contains("notes.txt"))
        assertTrue(prompt.contains("важная строка"))
    }

    @Test
    fun imageContextStatesImageIsPassedAlongsideQuestion() {
        val prompt = AttachmentPromptContext.combine(
            "Что изображено?",
            listOf(AttachmentPromptContext.image("photo.jpg"))
        )

        assertTrue(prompt.contains("photo.jpg"))
        assertTrue(prompt.contains("передаётся модели вместе с текстом запроса"))
        assertTrue(prompt.contains("Используй визуальное содержимое изображения"))
        assertTrue(!prompt.contains("пиксели изображения не переданы"))
    }

    @Test
    fun attachmentContextIsBounded() {
        val longAttachment = "x".repeat(AttachmentPromptContext.MAX_ATTACHMENT_CONTEXT_CHARS + 500)
        val prompt = AttachmentPromptContext.combine("Вопрос", listOf(longAttachment))
        val context = prompt.substringAfter("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\n")

        assertEquals(AttachmentPromptContext.MAX_ATTACHMENT_CONTEXT_CHARS, context.length)
    }

    @Test
    fun noAttachmentsPreservesOriginalPrompt() {
        assertEquals("обычный вопрос", AttachmentPromptContext.combine("обычный вопрос", emptyList()))
    }
}
