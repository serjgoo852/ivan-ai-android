package com.ivan.ai.llm

import com.google.ai.edge.litertlm.Content
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaMultimodalInputTest {
    @Test
    fun imageBytesAndQuestionAreBundledIntoOneModelMessage() {
        val image = byteArrayOf(10, 20, 30, 40)

        val contents = buildMultimodalContents("Что изображено?", listOf(image))

        assertEquals(2, contents.contents.size)
        val imageContent = contents.contents[0] as Content.ImageBytes
        assertArrayEquals(image, imageContent.bytes)
        assertEquals("Что изображено?", (contents.contents[1] as Content.Text).text)
    }

    @Test
    fun multipleImagesArePreservedBeforeTheTextPrompt() {
        val first = byteArrayOf(1, 2, 3)
        val second = byteArrayOf(4, 5, 6)

        val contents = buildMultimodalContents("Сравни изображения", listOf(first, second))

        assertEquals(3, contents.contents.size)
        assertArrayEquals(first, (contents.contents[0] as Content.ImageBytes).bytes)
        assertArrayEquals(second, (contents.contents[1] as Content.ImageBytes).bytes)
        assertTrue(contents.contents[2] is Content.Text)
        assertEquals("Сравни изображения", contents.contents[2].toString())
    }

    @Test
    fun textOnlyRequestKeepsTheExistingTextContentShape() {
        val contents = buildMultimodalContents("Обычный вопрос", emptyList())

        assertEquals(1, contents.contents.size)
        assertEquals("Обычный вопрос", (contents.contents.single() as Content.Text).text)
    }
}
