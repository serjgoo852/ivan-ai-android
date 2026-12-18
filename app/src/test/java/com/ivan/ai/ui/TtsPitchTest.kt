package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsPitchTest {
    @Test
    fun keepsPitchInsideExpandedRange() {
        assertEquals(0.50f, TtsPitch.normalize(0.2f), 0.0001f)
        assertEquals(1.50f, TtsPitch.normalize(1.8f), 0.0001f)
        assertEquals(1.0f, TtsPitch.normalize(Float.NaN), 0.0001f)
    }

    @Test
    fun preservesNormalPitchAndBothEndpoints() {
        assertEquals(0.50f, TtsPitch.normalize(0.50f), 0.0001f)
        assertEquals(1.0f, TtsPitch.normalize(1.0f), 0.0001f)
        assertEquals(1.50f, TtsPitch.normalize(1.50f), 0.0001f)
        assertEquals(0.9f, TtsPitch.normalize(0.9f), 0.0001f)
    }

    @Test
    fun progressRangeHasNormalPitchAtItsCenter() {
        assertEquals(100, TtsPitch.MIN_PROGRESS + (TtsPitch.MAX_PROGRESS - TtsPitch.MIN_PROGRESS) / 2)
    }
}
