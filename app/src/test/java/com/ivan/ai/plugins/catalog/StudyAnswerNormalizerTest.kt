package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StudyAnswerNormalizerTest {
    @Test fun latexToPlainText() {
        assertEquals("3 · 4 · 2", StudyAnswerNormalizer.normalize("\$\$3 \\cdot 4 \\times 2\$\$"))
        assertEquals("(a) / (b)", StudyAnswerNormalizer.normalize("\\frac{a}{b}"))
        assertEquals("√(x² + 1)", StudyAnswerNormalizer.normalize("\\sqrt{x² + 1}"))
        assertEquals("(√(a)) / (b)", StudyAnswerNormalizer.normalize("\\frac{\\sqrt{a}}{b}"))
        assertEquals("Ответ: 2 и 3. Проверка.", StudyAnswerNormalizer.normalize("Ответ: 2 и 3. Проверка."))
        assertEquals("x ≠ 2, ax² + b² = 0, x₁ = 1, x₂ = 2, √D", StudyAnswerNormalizer.normalize("x \\neq 2, ax^2 + b^2 = 0, x_1 = 1, x_2 = 2, √(D)"))
        assertEquals("√D", StudyAnswerNormalizer.normalize("\\sqrt{D}"))
        assertFalse(StudyAnswerNormalizer.normalize("\\text{Ответ} \\neq x^2").contains("\\"))
    }
}
