package com.ivan.ai.llm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotSame
import org.junit.Test

class GemmaMultimodalInputTest {
    @Test
    fun imageBytesAndQuestionAreBundledIntoOneModelMessage() {
        val image = byteArrayOf(10, 20, 30, 40)

        val parts = buildMultimodalParts("Что изображено?", listOf(image))

        assertEquals(2, parts.size)
        val imagePart = parts[0] as GemmaInputPart.ImageBytes
        assertArrayEquals(image, imagePart.bytes)
        assertEquals("Что изображено?", (parts[1] as GemmaInputPart.Text).text)
    }

    @Test
    fun multipleImagesArePreservedBeforeTheTextPrompt() {
        val first = byteArrayOf(1, 2, 3)
        val second = byteArrayOf(4, 5, 6)

        val parts = buildMultimodalParts("Сравни изображения", listOf(first, second))

        assertEquals(3, parts.size)
        assertArrayEquals(first, (parts[0] as GemmaInputPart.ImageBytes).bytes)
        assertArrayEquals(second, (parts[1] as GemmaInputPart.ImageBytes).bytes)
        assertTrue(parts[2] is GemmaInputPart.Text)
        assertEquals("Сравни изображения", (parts[2] as GemmaInputPart.Text).text)
    }

    @Test
    fun documentRequestsGetLargerOutputBudgetWithoutChangingNormalChat() {
        assertEquals(512, selectOutputTokenLimit(false, 512, 768))
        assertEquals(768, selectOutputTokenLimit(true, 512, 768))
        assertEquals(256, selectOutputTokenLimit(false, true, 512, 768, 256))
        assertEquals(768, selectOutputTokenLimit(true, true, 512, 768, 256))
        assertEquals(512, selectOutputTokenLimit(false, false, 512, 768, 256))
    }

    @Test
    fun visionImageDimensionsAreBoundedTo512PixelsWithoutDistortingAspectRatio() {
        assertEquals(512 to 384, boundedVisionImageDimensions(4032, 3024))
        assertEquals(384 to 512, boundedVisionImageDimensions(3024, 4032))
        assertEquals(320 to 240, boundedVisionImageDimensions(320, 240))
        val wide = boundedVisionImageDimensions(9000, 4000)
        assertEquals(512, maxOf(wide.first, wide.second))
    }

    @Test
    fun documentGuidanceRequiresCompleteDatesNumbersAndSentences() {
        val prompt = "Вопрос: дата рождения?"
        assertEquals(prompt, addDocumentResponseGuidance(prompt, false))
        val guided = addDocumentResponseGuidance(prompt, true)
        assertTrue(guided.contains("сначала найди дату, указанную в документе"))
        assertTrue(guided.contains("не подставляй сегодняшнюю календарную дату"))
        assertTrue(guided.contains("Переписывай дату, имя, адрес и числовые значения полностью"))
        assertTrue(guided.contains("не обрывай ответ посреди слова, даты или числа"))
        assertTrue(guided.contains("\n\n[ТРЕБОВАНИЕ К ОТВЕТУ ПО ДОКУМЕНТУ]\n"))
    }

    @Test
    fun documentOutputReserveIsIncludedInTheSafeInputBudget() {
        assertEquals(1408, calculateSafeInputByteBudget(2048, 512, 128, 0, 0, 512))
        assertEquals(1152, calculateSafeInputByteBudget(2048, 768, 128, 0, 0, 512))
    }

    @Test
    fun imageTokensAreReservedBeforeBoundingTheTextPrompt() {
        val textOnlyBudget = calculateSafeInputByteBudget(2048, 512, 128, 700, 0, 512)
        val oneImageBudget = calculateSafeInputByteBudget(2048, 512, 128, 700, 1, 512)
        val twoImageBudget = calculateSafeInputByteBudget(2048, 512, 128, 700, 2, 512)

        assertEquals(708, textOnlyBudget)
        assertEquals(196, oneImageBudget)
        assertEquals(0, twoImageBudget)
        assertTrue(oneImageBudget < textOnlyBudget)
    }

    @Test
    fun textOnlyBudgetRemainsUnchangedWhenNoImagesAreAttached() {
        assertEquals(1408, calculateSafeInputByteBudget(2048, 512, 128, 0, 0, 512))
    }

    @Test
    fun documentContextSurvivesMoreThanTheTwoRetainedConversationTurns() {
        val context = GemmaSessionDocumentContext()
        val initial = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст документа: Ряд 18, место 15. Дата 18 декабря.\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nЧто в билете?"
        assertEquals(initial, context.resolve(initial))

        val second = context.resolve("Где моё место?")
        val third = context.resolve("Какая дата указана?")
        val fourth = context.resolve("Повтори номер ряда.")

        listOf(second, third, fourth).forEach { followUp ->
            assertTrue(followUp.contains("Ряд 18, место 15"))
            assertTrue(followUp.contains("Дата 18 декабря"))
            assertTrue(followUp.contains("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]"))
            assertFalse(followUp.contains("Что в билете?"))
        }
        assertTrue(context.hasDocument())
    }

    @Test
    fun retainedDocumentFollowUpStillUsesDocumentOutputBudget() {
        val context = GemmaSessionDocumentContext()
        context.resolve("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст билета: ряд 18, место 15.\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nПрочитай билет")
        val followUpPrompt = context.resolve("Где моё место?")

        assertTrue(followUpPrompt.contains("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]"))
        assertTrue(hasDocumentAttachmentPrompt(followUpPrompt))
        assertEquals(768, selectOutputTokenLimit(
            hasDocumentAttachmentPrompt(followUpPrompt), 512, 768
        ))
    }

    @Test
    fun conversationHistoryStoresOnlyQuestionInsteadOfDuplicatingPdfPayload() {
        val prompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nПолный текст билета: Ряд 18, место 15.\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nГде моё место?"

        assertEquals("Где моё место?", promptForConversationHistory(prompt))
        assertEquals("Обычный вопрос", promptForConversationHistory("Обычный вопрос"))
    }

    @Test
    fun documentDetectionSupportsExistingSessionContextLabels() {
        listOf("Текст документа: содержание", "Текст файла: содержание", "Текст билета: ряд 5", "PDF-документ «scan.pdf»")
            .forEach { body ->
                val prompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\\n$body\\n\\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\\nПрочитай"
                assertTrue(hasDocumentAttachmentPrompt(prompt))
            }
        assertFalse(hasDocumentAttachmentPrompt("Обычный вопрос: прочитай текст документа"))
    }

    @Test
    fun attachingAnImageClearsPreviousPdfContextAndDoesNotCacheImageCaptionAsDocument() {
        val context = GemmaSessionDocumentContext()
        val pdfPrompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст документа «guide.pdf»: дата 17 мая 2024 года.\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nПрочитай"
        context.resolve(pdfPrompt)
        assertTrue(context.hasDocument())

        val imagePrompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nПользователь прикрепил изображение «photo.jpg». Пиксели изображения передаются модели.\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nЧто на фото?"
        assertTrue(isImageOnlyAttachmentPrompt(imagePrompt))
        assertFalse(hasDocumentAttachmentPrompt(imagePrompt))
        context.resolve(imagePrompt)

        assertFalse(context.hasDocument())
        val followUp = context.resolve("Что ещё видно?")
        assertFalse(followUp.contains("guide.pdf"))
        assertFalse(followUp.contains("Текст документа"))
        assertEquals("Что ещё видно?", followUp)
    }

    @Test
    fun documentWithAnImageKeepsDocumentContextAndUsesDocumentOutputBudget() {
        val prompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст документа «guide.pdf»: дата 17 мая 2024 года.\nПользователь прикрепил изображение «page.jpg».\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nЧто указано?"
        assertTrue(hasDocumentAttachmentPrompt(prompt))
        assertFalse(isImageOnlyAttachmentPrompt(prompt))
        assertEquals(768, selectOutputTokenLimit(hasDocumentAttachmentPrompt(prompt), 512, 768))
    }

    @Test
    fun imageOnlyAttachmentUsesBoundedVisionOutputBudget() {
        val imagePrompt = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\\nПользователь прикрепил изображение «photo.jpg».\\n\\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\\nЧто на фото?"
        assertFalse(hasDocumentAttachmentPrompt(imagePrompt))
        assertEquals(256, selectOutputTokenLimit(
            hasDocumentAttachmentPrompt(imagePrompt), true, 512, 768, 256
        ))
    }

    @Test
    fun attachingAnotherDocumentReplacesThePreviousSessionDocument() {
        val context = GemmaSessionDocumentContext()
        context.resolve("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст документа «first.txt»: старое значение\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nПрочитай")
        val nextDocument = "[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст документа «second.txt»: новое значение\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nПрочитай"

        assertEquals(nextDocument, context.resolve(nextDocument))
        val followUp = context.resolve("Что там написано?")

        assertTrue(followUp.contains("second.txt"))
        assertTrue(followUp.contains("новое значение"))
        assertFalse(followUp.contains("first.txt"))
        assertFalse(followUp.contains("старое значение"))
    }

    @Test
    fun sessionDocumentContextCanBeClearedWithoutChangingOrdinaryPrompts() {
        val context = GemmaSessionDocumentContext()
        assertEquals("Обычный вопрос", context.resolve("Обычный вопрос"))
        context.resolve("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]\nТекст файла\n\n[ВОПРОС ПОЛЬЗОВАТЕЛЯ]\nВопрос")
        assertTrue(context.hasDocument())

        context.clear()

        assertFalse(context.hasDocument())
        assertEquals("Новый вопрос", context.resolve("Новый вопрос"))
    }

    @Test
    fun activeImageIsReusedForFollowUpQuestionsUntilSessionReset() {
        val context = GemmaSessionImageContext()
        val image = byteArrayOf(1, 2, 3)
        assertArrayEquals(image, context.resolve(listOf(image)).single())
        val followUp = context.resolve(emptyList())
        assertEquals(1, followUp.size)
        assertArrayEquals(image, followUp.single())
        assertNotSame(image, followUp.single())
        context.clear()
        assertTrue(context.resolve(emptyList()).isEmpty())
    }

    @Test
    fun retainedImageContextRemainsActiveForFollowUpShortcutRoutingUntilCleared() {
        val context = GemmaSessionImageContext()
        assertFalse(context.hasImages())
        context.resolve(listOf(byteArrayOf(7, 8, 9)))
        assertTrue(context.hasImages())
        context.resolve(emptyList())
        assertTrue(context.hasImages())
        context.clear()
        assertFalse(context.hasImages())
    }

    @Test
    fun attachingANewImageReplacesThePreviousActiveImage() {
        val context = GemmaSessionImageContext()
        val first = byteArrayOf(1, 2)
        val second = byteArrayOf(3, 4)
        context.resolve(listOf(first))
        assertArrayEquals(second, context.resolve(listOf(second)).single())
    }

    @Test
    fun pdfToPdfThenOverflowAndPhotoClearsRetainedDocumentAcrossControllerRecreation() {
        // GemmaProvider owns this process-level cache; recreating the overlay/controller
        // does not recreate the singleton or erase this state by itself.
        val documentContext = GemmaSessionDocumentContext()
        val imageContext = GemmaSessionImageContext()

        val firstPdf = """[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]
Текст документа «first.pdf»: старое заявление

[ВОПРОС ПОЛЬЗОВАТЕЛЯ]
Прочитай"""
        val secondPdf = """[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]
Текст документа «second.pdf»: ряд 18, место 15

[ВОПРОС ПОЛЬЗОВАТЕЛЯ]
Прочитай"""
        documentContext.resolve(firstPdf)
        documentContext.resolve(secondPdf)
        assertTrue(documentContext.hasDocument())
        assertTrue(documentContext.resolve("Где моё место?").contains("second.pdf"))
        assertFalse(documentContext.resolve("Где моё место?").contains("first.pdf"))

        // Match recoverAfterInputTooLong/resetConversationInternal: conversation history
        // and image cache are reset, while the document cache deliberately survives so
        // ordinary PDF follow-ups still work after a model-session rollover.
        imageContext.resolve(listOf(byteArrayOf(1, 2, 3)))
        imageContext.clear()
        assertTrue(documentContext.hasDocument())
        assertFalse(imageContext.hasImages())

        // Simulate a recreated overlay sending a photo with no caption marker at all.
        val photoPrompt = "Что ты видишь на фото?"
        val photoBytes = listOf(byteArrayOf(9, 8, 7, 6))
        val resolvedPhotoPrompt = documentContext.resolve(
            photoPrompt,
            hasIncomingImages = photoBytes.isNotEmpty()
        )
        val resolvedPhotoBytes = imageContext.resolve(photoBytes)

        assertFalse(documentContext.hasDocument())
        assertFalse(hasDocumentAttachmentPrompt(resolvedPhotoPrompt))
        assertEquals(photoPrompt, resolvedPhotoPrompt)
        assertEquals(1, resolvedPhotoBytes.size)
        assertArrayEquals(photoBytes.single(), resolvedPhotoBytes.single())
        assertEquals(256, selectOutputTokenLimit(
            hasDocumentAttachmentPrompt(resolvedPhotoPrompt), true, 512, 768, 256
        ))
        // Image-only output is reduced from 512 to 256 tokens; the existing 512-token
        // image reserve is unchanged, so the input budget grows rather than shrinking.
        assertEquals(452, calculateSafeInputByteBudget(2048, 256, 128, 700, 1, 512))
        // If a stale PDF were incorrectly retained, document output plus image reserve
        // would still leave no budget for this request.
        assertEquals(0, calculateSafeInputByteBudget(2048, 768, 128, 700, 1, 512))
    }


    @Test
    fun freshPhotoAfterOverflowResetUsesBoundedVisionBudgetWithoutRetainedPdf() {
        val documentContext = GemmaSessionDocumentContext()
        val imageContext = GemmaSessionImageContext()
        documentContext.resolve("""[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]
Текст документа «ticket.pdf»: ряд 18, место 15

[ВОПРОС ПОЛЬЗОВАТЕЛЯ]
Прочитай билет""")
        val previousPhoto = byteArrayOf(1, 2, 3)
        imageContext.resolve(listOf(previousPhoto))
        assertTrue(documentContext.hasDocument())
        assertTrue(imageContext.hasImages())

        // Match status-code-3 recovery: Conversation/history and retained image cache
        // are reset. The document cache survives the rollover by design.
        imageContext.clear()
        assertFalse(imageContext.hasImages())
        assertTrue(documentContext.hasDocument())

        // A newly attached photo carries real bytes but no PDF marker.
        val question = "Что ты видишь на фото?"
        val newPhoto = byteArrayOf(9, 8, 7, 6)
        val resolvedPrompt = documentContext.resolve(question, hasIncomingImages = true)
        val resolvedImages = imageContext.resolve(listOf(newPhoto))

        assertEquals(question, resolvedPrompt)
        assertFalse(documentContext.hasDocument())
        assertEquals(1, resolvedImages.size)
        assertArrayEquals(newPhoto, resolvedImages.single())
        assertEquals(256, selectOutputTokenLimit(false, true, 512, 768, 256))
        assertEquals(452, calculateSafeInputByteBudget(2048, 256, 128, 700, 1, 512))
        assertEquals(512 to 384, boundedVisionImageDimensions(4032, 3024))
    }

    @Test
    fun scannedPdfPageKeepsItsDocumentContextWhenImageBytesArePresent() {
        val context = GemmaSessionDocumentContext()
        val scannedPdfPrompt = """[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]
PDF-документ «scan.pdf»: 3 стр.

[ВОПРОС ПОЛЬЗОВАТЕЛЯ]
Прочитай"""
        val resolved = context.resolve(scannedPdfPrompt, hasIncomingImages = true)

        assertEquals(scannedPdfPrompt, resolved)
        assertTrue(context.hasDocument())
        assertTrue(hasDocumentAttachmentPrompt(resolved))
    }

    @Test
    fun userFacingErrorsNeverExposeInternalModelName() {
        val messages = listOf(
            localModelErrorMessage(null, outOfMemory = true),
            localModelErrorMessage(7), localModelErrorMessage(3),
            localModelErrorMessage(9), localModelErrorMessage(13),
            localModelErrorMessage(99, detail = "Native failure"),
            localModelErrorMessage(99, detail = "Движок Gemma не инициализирован."),
            localModelErrorMessage(99, detail = "Gemma runtime failure")
        )
        assertTrue(messages.all { !it.contains("Gemma", ignoreCase = true) })
        assertTrue(messages.all { !it.contains("джемма", ignoreCase = true) })
    }    @Test
    fun imageRequestsAskForCompleteSentencesAndNamedCounts() {
        val prompt = "Посчитай печати"
        assertEquals(prompt, addImageResponseGuidance(prompt, hasImage = false))

        val guided = addImageResponseGuidance(prompt, hasImage = true)
        assertTrue(guided.contains("законченными, грамматически полными фразами"))
        assertTrue(guided.contains("сначала прочитай дату"))
        assertTrue(guided.contains("не подставляй сегодняшнюю календарную дату"))
        assertTrue(guided.contains("число, и сам объект"))
        assertTrue(guided.contains("не заканчивай ответ сразу после числа"))
        assertTrue(guided.contains("Вижу 1 печать"))
    }

    @Test
    fun textOnlyRequestKeepsTheExistingTextContentShape() {
        val parts = buildMultimodalParts("Обычный вопрос", emptyList())

        assertEquals(1, parts.size)
        assertEquals("Обычный вопрос", (parts.single() as GemmaInputPart.Text).text)
    }
    @Test
    fun imageContextSurvivesMultipleFollowUpsAndSessionRecovery() {
        val context = GemmaSessionImageContext()
        val originalPhoto = byteArrayOf(11, 22, 33, 44)

        assertEquals(1, context.resolve(listOf(originalPhoto)).size)
        repeat(2) {
            val followUpImages = context.resolve(emptyList())
            assertEquals(1, followUpImages.size)
            assertArrayEquals(originalPhoto, followUpImages.single())
        }

        // A model Conversation reset must not clear the session-level attachment cache.
        val afterRecovery = context.resolve(emptyList())
        assertEquals(1, afterRecovery.size)
        assertArrayEquals(originalPhoto, afterRecovery.single())

        val replacementPhoto = byteArrayOf(55, 66)
        assertArrayEquals(replacementPhoto, context.resolve(listOf(replacementPhoto)).single())
        assertArrayEquals(replacementPhoto, context.resolve(emptyList()).single())
    }

    @Test
    fun explicitImageContextClearPreventsOldPhotoFromLeakingIntoNextTextRetry() {
        val context = GemmaSessionImageContext()
        context.resolve(listOf(byteArrayOf(1, 2, 3)))

        context.clear()

        assertFalse(context.hasImages())
        assertTrue(context.resolve(emptyList()).isEmpty())
    }

}
