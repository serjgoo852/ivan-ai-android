package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline reference cases for later Gemma evaluation.
 * These tests validate corpus coverage, not model-generated answers.
 */
class AssistantBehaviorCasesTest {
    private data class Case(val prompt: String, val expected: String, val rationale: String)

    private val logicCases = listOf(
        Case("Что тяжелее: 1 кг железа или 1 кг ваты?",
            "Одинаково: по 1 кг.", "Сравнивается масса, а не объём или плотность."),
        Case("Два предмета имеют одинаковую массу, но разную плотность. Какой тяжелее?",
            "При одинаковой массе их вес одинаков; объём будет разным.",
            "Плотность влияет на объём при фиксированной массе."),
        Case("У отца пять сыновей. У каждого сына есть одна сестра. Сколько всего детей?",
            "Шесть: пять сыновей и одна общая сестра.",
            "Не считать отдельную сестру для каждого сына."),
        Case("Три яйца варятся вместе десять минут. Сколько времени нужно на варку?",
            "Десять минут.", "Все яйца варятся одновременно.")
    )

    private val conversationCases = listOf(
        Case("Ты здесь?", "Да, я здесь. Что нужно?", "Коротко и естественно."),
        Case("Как дела?", "Всё нормально. Чем помочь?", "Без канцелярита и длинного вступления."),
        Case("Спасибо.", "Пожалуйста.", "Естественная краткая реакция."),
        Case("Объясни, почему лёд плавает.",
            "Лёд менее плотный, чем жидкая вода, поэтому он держится на поверхности.",
            "Простой ответ по существу без лишней воды.")
    )

    @Test fun logicSetCoversDensityMassAndAttentionTraps() {
        assertEquals(4, logicCases.size)
        assertTrue(logicCases.any { it.prompt.contains("плотност") })
        assertTrue(logicCases.any { it.prompt.contains("1 кг") })
        assertTrue(logicCases.any { it.prompt.contains("сестра") })
        assertTrue(logicCases.all { it.expected.isNotBlank() && it.rationale.isNotBlank() })
    }

    @Test fun conversationSetCoversShortNaturalPhoneLikeReplies() {
        assertEquals(4, conversationCases.size)
        assertTrue(conversationCases.all { it.prompt.isNotBlank() && it.expected.isNotBlank() })
        assertTrue(conversationCases.all { it.expected.length <= 150 })
        assertFalse(conversationCases.any { it.expected.contains("В рамках данного запроса") })
    }
}
