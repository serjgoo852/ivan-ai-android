package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsPitchTest {
    @Test
    fun keepsPitchInsideSafeRange() {
        assertEquals(0.75f, TtsPitch.normalize(0.2f), 0.0001f)
        assertEquals(1.25f, TtsPitch.normalize(1.8f), 0.0001f)
        assertEquals(1.0f, TtsPitch.normalize(Float.NaN), 0.0001f)
    }

    @Test
    fun preservesNormalPitch() {
        assertEquals(1.0f, TtsPitch.normalize(1.0f), 0.0001f)
        assertEquals(0.9f, TtsPitch.normalize(0.9f), 0.0001f)
    }
}
