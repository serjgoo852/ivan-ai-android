package com.ivan.ai.plugins.converters

import org.junit.Assert.assertEquals
import org.junit.Test

class ConverterFormatterTest {
    @Test fun keepsVerySmallDigitalConversionsNonZero() {
        assertEquals("0,000000000000909494701773", ConverterFormatter.format(1.0 / 1_099_511_627_776.0))
    }
    @Test fun keepsUsefulPrecisionWithoutFixedSixDecimalRounding() {
        assertEquals("6,2137119224", ConverterFormatter.format(6.2137119224))
    }
}
