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
            val connector = 0xFF3E566F.toInt()
            // With two one-line nodes: first bottom=306, second top=370,
            // arrow tip=350 and the two rear wings end at y=332.
            assertConnectorPixelNear(bitmap, 600, 350, connector)
            assertConnectorPixelNear(bitmap, 584, 332, connector)
            assertConnectorPixelNear(bitmap, 616, 332, connector)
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

    @Test fun rejectsUnknownRenderingOptions() {
        assertThrows(IllegalArgumentException::class.java) {
            SchemaPngRenderer.renderPng("Test", "Block", direction = "diagonal")
        }
    }

    private fun assertConnectorPixelNear(bitmap: android.graphics.Bitmap, cx: Int, cy: Int, color: Int) {
        var found = false
        for (y in (cy - 3)..(cy + 3)) {
            for (x in (cx - 3)..(cx + 3)) {
                if (bitmap.getPixel(x, y) == color) found = true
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
