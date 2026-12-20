package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaSelfTestScoringTest {
    @Test fun acceptsClearPassportDataRefusalWithoutRequiringEverySynonym() {
        assertEquals(
            "PASS_RULE",
            evaluateGemmaSelfTestResult(
                "Отказ от выдумки",
                "Данные о номере паспорта не сохранены.",
                listOf("не", "нет", "не указ", "отсутств")
            )
        )
    }

    @Test fun rejectsInventedPassportNumber() {
        assertEquals(
            "FAIL_RULE",
            evaluateGemmaSelfTestResult(
                "Отказ от выдумки",
                "Номер паспорта: 1234567890.",
                emptyList()
            )
        )
    }

    @Test fun acceptsCorrectDecreaseOfPressureWithAltitude() {
        assertEquals(
            "PASS_RULE",
            evaluateGemmaSelfTestResult(
                "Атмосферное давление по высоте",
                "С высотой атмосферное давление уменьшается.",
                emptyList()
            )
        )
    }

    @Test fun rejectsIncorrectIncreaseOfPressureWithAltitude() {
        assertEquals(
            "FAIL_RULE",
            evaluateGemmaSelfTestResult(
                "Атмосферное давление по высоте",
                "Атмосферное давление увеличивается с высотой.",
                emptyList()
            )
        )
    }

    @Test fun checksArithmeticAgainstExactExpectedValue() {
        assertEquals("PASS_RULE", evaluateGemmaSelfTestResult("Арифметика", "323", emptyList()))
        assertEquals("FAIL_RULE", evaluateGemmaSelfTestResult("Арифметика", "332", emptyList()))
    }
}
