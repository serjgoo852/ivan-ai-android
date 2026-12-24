package com.ivan.ai.plugins

import android.graphics.BitmapFactory
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class SchemaPngPluginTest {
    @Test fun descriptorIsLocalAndNeedsNoPermissions() {
        val plugin = SchemaPngPlugin()
        assertEquals("diagram.png", plugin.descriptor.id)
        assertTrue(plugin.descriptor.requiredPermissions.isEmpty())
        assertTrue(plugin.descriptor.enabledByDefault)
        assertEquals("1.0.0", plugin.descriptor.version)
    }

    @Test fun rejectsUnknownTool() {
        val result = SchemaPngPlugin().execute(null, "unknown", emptyMap())
        assertEquals("NOT_FOUND", (result as PluginResult.Failure).code)
    }

    @Test fun rejectsEmptyDiagramWithActionableFailure() {
        val result = SchemaPngPlugin().execute(
            null, SchemaPngPlugin.TOOL_RENDER, mapOf("title" to "Test", "nodes" to " \n ")
        )
        assertEquals("RENDER_FAILED", (result as PluginResult.Failure).code)
        assertTrue(result.message.contains("between 1"))
    }

    @Test fun rejectsTooManyNodesWithValidationFailure() {
        val nodes = (1..13).joinToString("\\n") { "Блок $it" }
        val result = SchemaPngPlugin().execute(
            null, SchemaPngPlugin.TOOL_RENDER, mapOf("title" to "Test", "nodes" to nodes)
        ) as PluginResult.Failure
        assertEquals("RENDER_FAILED", result.code)
        assertTrue(result.message.contains("between 1 and 12"))
    }

    @Test fun rendersPngWithLegacyInputDefaults() {
        val result = SchemaPngPlugin().execute(
            null, SchemaPngPlugin.TOOL_RENDER, mapOf("title" to "Legacy", "nodes" to "One\nTwo")
        ) as PluginResult.Success
        assertEquals("image/png", result.mimeType)
        val bitmap = BitmapFactory.decodeByteArray(result.outputBytes!!, 0, result.outputBytes.size)
        assertNotNull(bitmap)
        assertEquals(1200, bitmap!!.width)
        bitmap.recycle()
    }
}
