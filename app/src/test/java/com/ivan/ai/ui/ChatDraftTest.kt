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
    fun secondSubmissionIsBlockedWhileAnAssistantReplyIsGenerating() {
        assertTrue(canStartChatSubmission(false))
        assertFalse(canStartChatSubmission(true))
    }

    @Test
    fun busyGenerationNoticeIsRecognizedForSuppressionNotAsAnAssistantReply() {
        val notice = "Иван уже готовит ответ. Дождитесь завершения."
        assertTrue(shouldIgnoreBusyGenerationNotice(notice, notice))
        assertTrue(shouldIgnoreBusyGenerationNotice("  Иван уже готовит ответ. Дождитесь завершения!  ", notice))
        assertTrue(shouldIgnoreBusyGenerationNotice("Жду", notice))
        assertTrue(shouldIgnoreBusyGenerationNotice(" Жду… ", notice))
        assertTrue(shouldIgnoreBusyGenerationNotice("Подождите!", notice))
        assertFalse(shouldIgnoreBusyGenerationNotice("Я подожду вас снаружи.", notice))
        assertFalse(shouldIgnoreBusyGenerationNotice("Не удалось открыть файл.", notice))
        assertFalse(shouldIgnoreBusyGenerationNotice(null, notice))
    }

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
        assertTrue(submission.prompt.contains("Пиксели изображения передаются модели"))
        assertEquals(listOf("content://photo"), submission.imageUris)
        assertEquals("Что изображено?", submission.message)
    }

    @Test
    fun pdfReferenceStaysBoundToTheQuestionUntilSubmission() {
        val draft = ChatDraft()
        val pdf = ChatMessage("contract.pdf прикреплён", isFromUser = true)
        draft.addAttachment(
            AttachmentPromptContext.scannedPdf("contract.pdf", 8),
            pdf,
            "contract.pdf",
            documentUri = "content://documents/contract"
        )
        draft.replaceText("Прочитай страницу 4")

        val submission = draft.prepareSubmission()

        assertNotNull(submission)
        assertEquals(listOf("content://documents/contract"), submission!!.documentUris)
        assertTrue(submission.prompt.contains("первая страница"))
        assertEquals(listOf(pdf), submission.attachments)
        assertTrue(draft.stagedAttachments().isEmpty())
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
    fun selectedImageIsVisibleInDraftAndCanBeRemovedBeforeSending() {
        val draft = ChatDraft()
        val image = ChatMessage("content://photo", ChatMessageType.IMAGE, true)

        draft.addAttachment(AttachmentPromptContext.image("screenshot.png"), image, "screenshot.png")

        val staged = draft.stagedAttachments()
        assertEquals(1, staged.size)
        assertEquals("screenshot.png", staged.single().displayName)
        assertEquals(image, staged.single().message)
        assertTrue(draft.hasAttachments())
        assertTrue(draft.currentText().isEmpty())

        assertTrue(draft.removeAttachment(0))
        assertTrue(draft.stagedAttachments().isEmpty())
        assertFalse(draft.hasAttachments())
        assertFalse(draft.canSubmit())
    }

    @Test
    fun multipleFilesAndImageRemainStagedTogetherWithQuestionUntilSend() {
        val draft = ChatDraft()
        val textFile = ChatMessage("report.txt прикреплён", isFromUser = true)
        val image = ChatMessage("content://screenshot", ChatMessageType.IMAGE, true)
        draft.addAttachment("текст документа: итоговый отчёт", textFile, "report.txt")
        draft.addAttachment(AttachmentPromptContext.image("screenshot.png"), image, "screenshot.png")
        draft.replaceText("Сравни документ со скриншотом")

        assertEquals(listOf("report.txt", "screenshot.png"), draft.stagedAttachments().map { it.displayName })
        assertEquals(2, draft.stagedAttachments().size)
        val submission = draft.prepareSubmission()

        assertNotNull(submission)
        assertEquals("Сравни документ со скриншотом", submission!!.message)
        assertTrue(submission.prompt.contains("итоговый отчёт"))
        assertTrue(submission.prompt.contains("screenshot.png"))
        assertEquals(listOf(textFile, image), submission.attachments)
        assertEquals(listOf("content://screenshot"), submission.imageUris)
        assertTrue(draft.stagedAttachments().isEmpty())
    }

    @Test
    fun imageIsClearedAfterSubmissionAndDoesNotLeakIntoNextTextTurn() {
        val draft = ChatDraft()
        val image = ChatMessage("content://photo", ChatMessageType.IMAGE, true)
        draft.addAttachment(AttachmentPromptContext.image("photo.jpg"), image)
        draft.replaceText("Что на фото?")
        val first = draft.prepareSubmission()
        assertEquals(listOf("content://photo"), first!!.imageUris)
        assertTrue(draft.stagedAttachments().isEmpty())
        draft.replaceText("Уточняющий вопрос")
        val second = draft.prepareSubmission()
        assertNotNull(second)
        assertTrue(second!!.imageUris.isEmpty())
        assertEquals("Уточняющий вопрос", second.message)
    }

    @Test
    fun emptyDraftCannotBeSubmitted() {
        val draft = ChatDraft()

        assertFalse(draft.canSubmit())
        assertNull(draft.prepareSubmission())
    }
    @Test
    fun repeatOfPhotoQuestionRestoresTheImmediatelyPrecedingImageUri() {
        val photo = ChatMessage("content://photo/123", ChatMessageType.IMAGE, true)
        val question = ChatMessage("Какая порода собаки?", isFromUser = true)
        val messages = listOf(ChatMessage("Привет"), photo, question, ChatMessage("Похоже на собаку."))

        assertEquals(listOf("content://photo/123"), repeatImageUris(messages, 2))
    }

    @Test
    fun textOnlyRepeatDoesNotReuseAnOlderPhotoFromPreviousTurn() {
        val oldPhoto = ChatMessage("content://old-photo", ChatMessageType.IMAGE, true)
        val oldQuestion = ChatMessage("Что на фото?", isFromUser = true)
        val oldAnswer = ChatMessage("Описание изображения.")
        val currentQuestion = ChatMessage("Сколько будет два плюс два?", isFromUser = true)
        val messages = listOf(oldPhoto, oldQuestion, oldAnswer, currentQuestion)

        assertTrue(repeatImageUris(messages, 3).isEmpty())
    }

    @Test
    fun repeatIgnoresInvalidIndicesAndNonUserMessages() {
        val messages = listOf(ChatMessage("Ответ помощника"))
        assertTrue(repeatImageUris(messages, -1).isEmpty())
        assertTrue(repeatImageUris(messages, 0).isEmpty())
    }

}
