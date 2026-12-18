package com.ivan.ai.llm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun imageTokensAreReservedBeforeBoundingTheTextPrompt() {
        val textOnlyBudget = calculateSafeInputByteBudget(2048, 256, 128, 700, 0, 512)
        val oneImageBudget = calculateSafeInputByteBudget(2048, 256, 128, 700, 1, 512)
        val twoImageBudget = calculateSafeInputByteBudget(2048, 256, 128, 700, 2, 512)

        assertEquals(964, textOnlyBudget)
        assertEquals(452, oneImageBudget)
        assertEquals(0, twoImageBudget)
        assertTrue(oneImageBudget < textOnlyBudget)
    }

    @Test
    fun textOnlyBudgetRemainsUnchangedWhenNoImagesAreAttached() {
        assertEquals(1664, calculateSafeInputByteBudget(2048, 256, 128, 0, 0, 512))
    }

    @Test
    fun textOnlyRequestKeepsTheExistingTextContentShape() {
        val parts = buildMultimodalParts("Обычный вопрос", emptyList())

        assertEquals(1, parts.size)
        assertEquals("Обычный вопрос", (parts.single() as GemmaInputPart.Text).text)
    }
}
