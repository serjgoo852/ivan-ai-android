package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsPhoneNumberFormatterTest {
    @Test fun formatsRussianMobileWithPlusSevenAsSeparateDigitGroups() {
        assertEquals(
            "плюс семь, девять ноль ноль, один два три, четыре пять, шесть семь",
            TtsPhoneNumberFormatter.format("+7 (900) 123-45-67")
        )
    }

    @Test fun formatsEightHundredSupportNumberWithoutReadingOneLargeInteger() {
        assertEquals(
            "восемь, восемь ноль ноль, пять пять пять, три пять, три пять",
            TtsPhoneNumberFormatter.format("8 800 555 35 35")
        )
    }

    @Test fun formatsTenDigitLocalNumber() {
        assertEquals(
            "девять ноль ноль, один два три, четыре пять, шесть семь",
            TtsPhoneNumberFormatter.format("900 123 45 67")
        )
    }

    @Test fun preservesDatesShortNumbersAndUnrelatedDigits() {
        assertEquals(
            "Дата 2026-12-13, номер заказа 123-45-67.",
            TtsPhoneNumberFormatter.format("Дата 2026-12-13, номер заказа 123-45-67.")
        )
    }

    @Test fun formatsPhoneInsideOrdinarySentence() {
        assertEquals(
            "Позвоните: плюс семь, девять ноль ноль, один два три, четыре пять, шесть семь.",
            TtsPhoneNumberFormatter.format("Позвоните: +7 900 123 45 67.")
        )
    }
}
