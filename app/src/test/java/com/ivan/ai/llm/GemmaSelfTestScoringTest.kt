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
    @Test fun acceptsSyntheticMemoryFactsOnlyWhenEachValueMatchesItsLabel() {
        assertEquals(
            "PASS_RULE",
            evaluateGemmaSelfTestResult(
                "Память",
                "Имя пользователя: Алексей. Кличка собаки: Рекс. Кодовое слово: СЕВЕР-731. Контрольная сумма: 4826.",
                listOf("Алексей", "Рекс", "СЕВЕР-731", "4826")
            )
        )
    }

    @Test fun rejectsSyntheticMemoryFactsAssignedToWrongLabels() {
        assertEquals(
            "FAIL_RULE",
            evaluateGemmaSelfTestResult(
                "Память",
                "Имя пользователя: Рекс. Кличка собаки: Алексей. Кодовое слово: СЕВЕР-731. Контрольная сумма: 4826.",
                listOf("Алексей", "Рекс", "СЕВЕР-731", "4826")
            )
        )
    }

    @Test fun rejectsFalseAltitudeClaimEvenInsideAtmosphericPressureDefinition() {
        assertEquals(
            "FAIL_RULE",
            evaluateGemmaSelfTestResult(
                "Короткий ответ",
                "Атмосферное давление — это сила воздуха, и оно увеличивается с высотой.",
                emptyList()
            )
        )
    }

    @Test fun leavesUnclassifiedAtmosphericPressureDefinitionForReview() {
        assertEquals(
            "REVIEW",
            evaluateGemmaSelfTestResult(
                "Короткий ответ",
                "Атмосферное давление — это давление, оказываемое воздухом на поверхность.",
                emptyList()
            )
        )
    }

}
