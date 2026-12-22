package com.ivan.ai.plugins

import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationStore
import org.junit.Assert.*
import org.junit.Test

class RadioPluginTest {
    @Test fun exposesExpectedControlTools() {
        val plugin = RadioPlugin()
        assertEquals("builtin.radio", plugin.descriptor.id)
        assertTrue(plugin.descriptor.enabledByDefault)
        assertEquals(setOf("play", "pause", "stop", "next", "previous"), plugin.descriptor.tools.map { it.id }.toSet())
    }
    @Test fun acceptsHttpsStationUrl() {
        assertTrue(RadioStation.isValidStreamUrl("https://example.com/live.mp3"))
    }
    @Test fun rejectsUnsafeOrMalformedStreamUrls() {
        assertFalse(RadioStation.isValidStreamUrl("http://example.com/stream"))
        assertFalse(RadioStation.isValidStreamUrl("javascript:alert(1)"))
        assertFalse(RadioStation.isValidStreamUrl("https://user:pass@example.com/stream"))
    }

    @Test fun deduplicatesByCanonicalUrlAndNormalizedStationName() {
        val first = RadioStation("1", "Авторадио Минск", "https://RADIO.example/live/", userAdded = false)
        val sameUrl = RadioStation("2", "Другая подпись", "https://radio.example/live", userAdded = true)
        val sameName = RadioStation("3", "Авторадио-Минск", "https://mirror.example/stream")
        val unique = RadioStation("4", "Европа Плюс", "https://europe.example/live")
        assertEquals(listOf(first, unique), RadioStationStore.deduplicate(listOf(first, sameUrl, sameName, unique)))
    }
}
