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

    @Test fun rejectsUnknownRenderingOptions() {
        assertThrows(IllegalArgumentException::class.java) {
            SchemaPngRenderer.renderPng("Test", "Block", direction = "diagonal")
        }
    }

    private fun assertPngSignature(bytes: ByteArray) {
        assertTrue(bytes.size > 32)
        assertArrayEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            bytes.copyOfRange(0, 8)
        )
    }
}
