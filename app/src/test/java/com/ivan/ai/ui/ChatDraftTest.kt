package com.ivan.ai.ui

import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDraftTest {
    @Test
    fun repeatedMessageReplacesEditableDraftWithoutSubmitting() {
        val draft = ChatDraft()
        draft.replaceText("старый текст")

        draft.replaceText("Повторённый текст")

        assertEquals("Повторённый текст", draft.currentText())
        assertTrue(draft.canSubmit())
    }

    @Test
    fun recognizedSpeechIsAppendedToDraftForReview() {
        val draft = ChatDraft()
        draft.replaceText("Мой вопрос")

        val updated = draft.appendRecognizedText("распознанная фраза")

        assertEquals("Мой вопрос\nраспознанная фраза", updated)
        assertEquals(updated, draft.currentText())
        assertTrue(draft.canSubmit())
    }

    @Test
    fun attachmentStaysInDraftUntilExplicitSubmissionPreparation() {
        val draft = ChatDraft()
        val attachmentMessage = ChatMessage("notes.txt прикреплён", isFromUser = true)
        draft.addAttachment("содержимое файла: важная строка", attachmentMessage)

        assertTrue(draft.hasAttachments())
        assertTrue(draft.canSubmit())
        assertTrue(draft.currentText().isEmpty())
        assertTrue(draft.hasAttachments())

        draft.replaceText("Что находится в файле?")
        val submission = draft.prepareSubmission()

        assertNotNull(submission)
        assertEquals("Что находится в файле?", submission!!.message)
        assertTrue(submission.prompt.contains("Что находится в файле?"))
        assertTrue(submission.prompt.contains("важная строка"))
        assertEquals(listOf(attachmentMessage), submission.attachments)
        assertFalse(draft.hasAttachments())
        assertFalse(draft.canSubmit())
    }

    @Test
    fun imageCanBeSubmittedWithUserQuestionAndKeepsPreviewMessage() {
        val draft = ChatDraft()
        val image = ChatMessage("content://photo", ChatMessageType.IMAGE, true)
        draft.addAttachment(AttachmentPromptContext.image("photo.jpg"), image)
        draft.replaceText("Что изображено?")

        val submission = draft.prepareSubmission()

        assertNotNull(submission)
        assertEquals(listOf(image), submission!!.attachments)
        assertTrue(submission.prompt.contains("photo.jpg"))
        assertTrue(submission.prompt.contains("пиксели изображения не переданы"))
        assertEquals("Что изображено?", submission.message)
    }

    @Test
    fun attachmentOnlyDraftCanBeSentWithoutAddingAnUnlocalizedQuestion() {
        val draft = ChatDraft()
        val file = ChatMessage("file.txt прикреплён", isFromUser = true)
        draft.addAttachment("содержимое файла", file)

        val submission = draft.prepareSubmission()

        assertNotNull(submission)
        assertEquals("", submission!!.message)
        assertTrue(submission.prompt.contains("содержимое файла"))
        assertEquals(listOf(file), submission.attachments)
    }

    @Test
    fun emptyDraftCannotBeSubmitted() {
        val draft = ChatDraft()

        assertFalse(draft.canSubmit())
        assertNull(draft.prepareSubmission())
    }
}
