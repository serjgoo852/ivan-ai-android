package com.ivan.ai.plugins

import android.graphics.BitmapFactory
import com.ivan.ai.plugins.builtin.SchemaPngRenderer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class SchemaPngRendererTest {
    @Test fun trimsAndSkipsEmptyLines() {
        assertEquals(listOf("Первый", "Второй"), SchemaPngRenderer.normalizeNodes("  Первый  \n\n Второй "))
    }

    @Test fun rejectsMoreThanMaximumNodes() {
        val input = (1..13).joinToString("\n") { "Блок $it" }
        assertThrows(IllegalArgumentException::class.java) { SchemaPngRenderer.normalizeNodes(input) }
    }

    @Test fun rejectsOversizedLabel() {
        assertThrows(IllegalArgumentException::class.java) {
            SchemaPngRenderer.normalizeNodes("А".repeat(SchemaPngRenderer.MAX_LABEL_LENGTH + 1))
        }
    }

    @Test fun createsDecodableVerticalPngAndWrapsLongLabels() {
        val label = "Длинная подпись для проверки переноса текста внутри блока ".repeat(3)
        val bytes = SchemaPngRenderer.renderPng("Проверка", label, "vertical", "rounded", "blue")
        assertPngSignature(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(bitmap)
        assertEquals(1200, bitmap!!.width)
        assertTrue(bitmap.height > 300)
        bitmap.recycle()
    }

    @Test fun supportsHorizontalDirectionShapesAndPalettes() {
        val bytes = SchemaPngRenderer.renderPng(
            "Горизонтальная схема",
            "Начало\nПроверка\nЗавершение",
            direction = "horizontal",
            shape = "oval",
            paletteName = "green"
        )
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(bitmap)
        assertTrue(bitmap!!.width < 1200)
        assertTrue(bitmap.height < 900)
        bitmap.recycle()
    }

    @Test fun verticalArrowheadIsVisibleAndSetBackFromNextNode() {
        val bytes = SchemaPngRenderer.renderPng(
            "Проверка стрелки",
            listOf("Первый блок", "Второй блок").joinToString("\n"),
            direction = "vertical",
            paletteName = "blue"
        )
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(bitmap)
        bitmap!!
        try {
            val connector = 0xFF172B47.toInt()
            // With two one-line nodes: first bottom=306, second top=370.
            // Tip is inset 26 px from the next block; wings trail 20 px behind it.
            assertConnectorPixelNear(bitmap, 600, 344, connector)
            assertConnectorPixelNear(bitmap, 574, 320, connector)
            assertConnectorPixelNear(bitmap, 626, 320, connector)
            // No arrowhead stroke should intrude into the next node's fill.
            for (y in 362..366) {
                for (x in 596..604) {
                    assertNotEquals("Arrow must stop above the next block", connector, bitmap.getPixel(x, y))
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun horizontalArrowheadIsVisibleAndClearOfBothBlocks() {
        val bytes = SchemaPngRenderer.renderPng(
            "Горизонтальная стрелка",
            "Первый блок\nВторой блок",
            direction = "horizontal",
            paletteName = "blue"
        )
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(bitmap)
        bitmap!!
        try {
            val connector = 0xFF263F59.toInt()
            // First block right=320, second block left=368; tip=344.
            assertConnectorPixelNear(bitmap, 344, 238, connector)
            assertConnectorPixelNear(bitmap, 320, 216, connector)
            assertConnectorPixelNear(bitmap, 320, 260, connector)
            for (x in 360..364) {
                for (y in 234..242) {
                    assertNotEquals("Arrow must stop before the next block", connector, bitmap.getPixel(x, y))
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsUnknownRenderingOptions() {
        assertThrows(IllegalArgumentException::class.java) {
            SchemaPngRenderer.renderPng("Test", "Block", direction = "diagonal")
        }
    }

    private fun assertConnectorPixelNear(bitmap: android.graphics.Bitmap, cx: Int, cy: Int, color: Int) {
        var found = false
        for (y in (cy - 3)..(cy + 3)) {
            for (x in (cx - 3)..(cx + 3)) {
                val pixel = bitmap.getPixel(x, y)
                val distance =
                    kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(color)) +
                    kotlin.math.abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(color)) +
                    kotlin.math.abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(color))
                if (distance < 320) found = true
            }
        }
        assertTrue("Expected visible connector pixel near ($cx, $cy)", found)
    }

    private fun assertPngSignature(bytes: ByteArray) {
        assertTrue(bytes.size > 32)
        assertArrayEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            bytes.copyOfRange(0, 8)
        )
    }
}
