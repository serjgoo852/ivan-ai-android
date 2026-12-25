package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class StudyAnswerNormalizerTest {
    @Test fun latexToPlainText() {
        assertEquals("3 · 4 × 2", StudyAnswerNormalizer.normalize("\$\$3 \\cdot 4 \\times 2\$\$"))
        assertEquals("(a) / (b)", StudyAnswerNormalizer.normalize("\\frac{a}{b}"))
        assertEquals("√(x² + 1)", StudyAnswerNormalizer.normalize("\\sqrt{x² + 1}"))
        assertEquals("(√(a)) / (b)", StudyAnswerNormalizer.normalize("\\frac{\\sqrt{a}}{b}"))
        assertEquals("Ответ: 2 и 3. Проверка.", StudyAnswerNormalizer.normalize("Ответ: 2 и 3. Проверка."))
    }
}
