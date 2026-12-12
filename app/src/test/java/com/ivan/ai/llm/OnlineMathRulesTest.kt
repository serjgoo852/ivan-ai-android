package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineMathRulesTest {
    @Test fun evaluatesTheReportedArithmeticChainToZero() {
        assertEquals("0", OnlineMathRules.evaluateRequest("2 + 2 - 2 + 2 - 4"))
    }

    @Test fun handlesPositiveNegativeAndZeroResults() {
        assertEquals("-2", OnlineMathRules.evaluateRequest("1 - 3"))
        assertEquals("0", OnlineMathRules.evaluateRequest("10 - 5 - 5"))
        assertEquals("12", OnlineMathRules.evaluateRequest("Сколько будет: 7 + 5?"))
    }

    @Test fun respectsOperatorPrecedenceParenthesesAndUnarySigns() {
        assertEquals("14", OnlineMathRules.evaluateRequest("2 + 3 * 4"))
        assertEquals("20", OnlineMathRules.evaluateRequest("(2 + 3) * 4"))
        assertEquals("-6", OnlineMathRules.evaluateRequest("-2 * 3"))
    }

    @Test fun supportsDecimalCommaAndSimpleChangeOrRemainderCalculations() {
        assertEquals("2.5", OnlineMathRules.evaluateRequest("Посчитай 5,5 - 3"))
        assertEquals("153", OnlineMathRules.evaluateRequest("Сдача: 500 - 347"))
        assertEquals("600", OnlineMathRules.evaluateRequest("Остаток: 1000 - 250 - 150"))
    }

    @Test fun rejectsUnsafeAmbiguousOrInvalidExpressions() {
        assertNull(OnlineMathRules.evaluateRequest("У меня 2 яблока и 2 груши"))
        assertNull(OnlineMathRules.evaluateRequest("2 +"))
        assertNull(OnlineMathRules.evaluateRequest("5 / 0"))
        assertNull(OnlineMathRules.evaluateRequest("открой сайт + 2"))
    }

    @Test fun addsTrustedComputedResultToTheEnrichedPromptContext() {
        val context = OnlineMathRules.trustedContext("2 + 2 - 2 + 2 - 4")
        assertTrue(context!!.contains("= 0."))
        assertTrue(context.contains("Не пересчитывай его"))
        assertNull(OnlineMathRules.trustedContext("Расскажи анекдот"))
    }
}
