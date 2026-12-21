package com.ivan.ai.plugins

import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.radio.RadioStation
import org.junit.Assert.*
import org.junit.Test

class RadioPluginTest {
    @Test fun exposesExpectedControlTools() {
        val plugin = RadioPlugin()
        assertEquals("builtin.radio", plugin.descriptor.id)
        assertTrue(plugin.descriptor.enabledByDefault)
        assertEquals(setOf("play", "pause", "stop", "next", "previous"), plugin.descriptor.tools.map { it.id }.toSet())
    }
    @Test fun defaultStationsHaveValidHttpsStreams() {
        assertEquals(3, RadioStation.DEFAULTS.size)
        assertTrue(RadioStation.DEFAULTS.all { RadioStation.isValidStreamUrl(it.streamUrl) })
    }
    @Test fun rejectsUnsafeOrMalformedStreamUrls() {
        assertFalse(RadioStation.isValidStreamUrl("http://example.com/stream"))
        assertFalse(RadioStation.isValidStreamUrl("javascript:alert(1)"))
        assertFalse(RadioStation.isValidStreamUrl("https://user:pass@example.com/stream"))
    }
}
