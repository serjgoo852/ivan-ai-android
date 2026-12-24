package com.ivan.ai.plugins

import android.graphics.BitmapFactory
import android.net.Uri
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.DiagramPngFileStore
import com.ivan.ai.plugins.builtin.DiagramRequestParser
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class DiagramPngPipelineTest {
    @Test fun requestRendersPersistsAndProducesChatImageUri() {
        val request = DiagramRequestParser.parse(
            "Создай горизонтальную схему: Запрос; Обработка; Ответ"
        )!!
        val rendered = SchemaPngPlugin().execute(
            null,
            SchemaPngPlugin.TOOL_RENDER,
            mapOf(
                "title" to request.title,
                "nodes" to request.nodes,
                "direction" to request.direction,
                "shape" to request.shape,
                "palette" to request.palette
            )
        ) as PluginResult.Success

        val directory = Files.createTempDirectory("ivan-diagram-test").toFile()
        try {
            val file = DiagramPngFileStore(directory).save(rendered.outputBytes!!)
            assertTrue(file.isFile)
            assertTrue(file.absolutePath.startsWith(directory.absolutePath))
            val chatImageUri = Uri.fromFile(file)
            assertEquals("file", chatImageUri.scheme)
            assertEquals(file.absolutePath, chatImageUri.path)

            val bitmap = BitmapFactory.decodeFile(chatImageUri.path)
            assertNotNull(bitmap)
            assertTrue(bitmap!!.width > 0 && bitmap.height > 0)
            bitmap.recycle()
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun fileStoreRejectsNonPngBytes() {
        val directory = Files.createTempDirectory("ivan-diagram-invalid").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) {
                DiagramPngFileStore(directory).save(byteArrayOf(1, 2, 3))
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
