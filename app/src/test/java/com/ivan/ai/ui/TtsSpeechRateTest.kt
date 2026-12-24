package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TtsSpeechRateTest {
    @Test fun clampsBothLimitsAndPreservesValuesInsideRange() {
        assertEquals(0.85f, TtsSpeechRate.normalize(0.1f), 0.0001f)
        assertEquals(1.15f, TtsSpeechRate.normalize(2f), 0.0001f)
        assertEquals(0.93f, TtsSpeechRate.normalize(0.93f), 0.0001f)
        assertEquals(1.0f, TtsSpeechRate.normalize(Float.NaN), 0.0001f)
        assertEquals(1.0f, TtsSpeechRate.normalize(Float.POSITIVE_INFINITY), 0.0001f)
    }
}

class TtsVoiceSelectionTest {
    private val voices = listOf(
        TtsVoiceOption("en-us", "en-US", "English"),
        TtsVoiceOption("ru-a", "ru-RU", "Russian A"),
        TtsVoiceOption("ru-b", "ru", "Russian B")
    )

    @Test fun exposesOnlyRussianVoices() {
        assertEquals(listOf("ru-a", "ru-b"), TtsVoiceSelection.russianVoices(voices).map { it.id })
    }

    @Test fun selectsRequestedVoiceAndFallsBackToSystemDefaultWhenUnavailable() {
        assertEquals("ru-b", TtsVoiceSelection.resolve("ru-b", voices)?.id)
        assertNull(TtsVoiceSelection.resolve("removed-id", voices))
        assertNull(TtsVoiceSelection.resolve(null, voices))
        assertNull(TtsVoiceSelection.resolve("en-us", voices))
    }
}
