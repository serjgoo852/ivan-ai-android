package com.ivan.ai.ui

import android.net.Uri
import com.ivan.ai.ui.openImageSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class ImageViewerSourceTest {
    @Test fun opensPrivateDiagramFileUriFromFilesOrCacheDirectory() {
        val context = RuntimeEnvironment.getApplication()
        val sourceFile = File(context.cacheDir, "viewer-source-test.png")
        val expected = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        try {
            sourceFile.writeBytes(expected)
            val actual = openImageSource(context, Uri.fromFile(sourceFile)).use { it.readBytes() }
            assertArrayEquals(expected, actual)
        } finally {
            sourceFile.delete()
        }
    }

    @Test fun rejectsUnsupportedUriSchemeWithActionableIOException() {
        val context = RuntimeEnvironment.getApplication()
        val error = assertThrows(IOException::class.java) {
            openImageSource(context, Uri.parse("https://example.invalid/image.png")).use { it.readBytes() }
        }
        org.junit.Assert.assertTrue(error.message.orEmpty().contains("Unsupported image URI scheme"))
    }
}
