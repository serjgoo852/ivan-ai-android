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
    }

    @Test
    fun documentGuidanceRequiresCompleteDatesNumbersAndSentences() {
        val prompt = "Вопрос: дата рождения?"
        assertEquals(prompt, addDocumentResponseGuidance(prompt, false))
        val guided = addDocumentResponseGuidance(prompt, true)
        assertTrue(guided.contains("переписывай дату, имя, адрес и числовые значения полностью"))
        assertTrue(guided.contains("не обрывай ответ посреди слова, даты или числа"))
        assertTrue(guided.contains("\\n\\n[ТРЕБОВАНИЕ К ОТВЕТУ ПО ДОКУМЕНТУ]\\n"))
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
    fun attachingANewImageReplacesThePreviousActiveImage() {
        val context = GemmaSessionImageContext()
        val first = byteArrayOf(1, 2)
        val second = byteArrayOf(3, 4)
        context.resolve(listOf(first))
        assertArrayEquals(second, context.resolve(listOf(second)).single())
    }

    @Test
    fun userFacingErrorsNeverExposeInternalModelName() {
        val messages = listOf(
            localModelErrorMessage(null, outOfMemory = true),
            localModelErrorMessage(7), localModelErrorMessage(3),
            localModelErrorMessage(9), localModelErrorMessage(13),
            localModelErrorMessage(99, detail = "Native failure")
        )
        assertTrue(messages.all { !it.contains("Gemma", ignoreCase = true) })
        assertTrue(messages.all { !it.contains("джемма", ignoreCase = true) })
    }    @Test
    fun imageRequestsAskForCompleteSentencesAndNamedCounts() {
        val prompt = "Посчитай печати"
        assertEquals(prompt, addImageResponseGuidance(prompt, hasImage = false))

        val guided = addImageResponseGuidance(prompt, hasImage = true)
        assertTrue(guided.contains("законченными, грамматически полными фразами"))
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
}
