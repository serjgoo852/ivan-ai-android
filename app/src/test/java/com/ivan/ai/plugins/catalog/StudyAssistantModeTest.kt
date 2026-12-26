package com.ivan.ai.plugins.catalog

import org.junit.Assert.*
import org.junit.Test

class StudyAssistantModeTest {
    @Test fun sameTaskHasDistinctModeKeysAndRequestedStructures() {
        val q = "Реши x² − 5 · x + 6 = 0"
        val modes = listOf(StudyAssistantQa.SIMPLE, StudyAssistantQa.STEPS, StudyAssistantQa.TEST)
        val keys = modes.map { StudyAssistantQa.requestKey(8, "Алгебра", it, q) }
        assertEquals(3, keys.toSet().size)
        val prompts = keys.map { StudyAssistantQa.prompt(it.grade, it.subject, it.mode, it.question)!! }
        assertEquals(3, prompts.toSet().size)
        assertTrue(prompts[0].contains("кратким выводом"))
        assertTrue(prompts[0].contains("1–2 короткие содержательные фразы"))
        assertTrue(prompts[1].contains("Дано"))
        assertTrue(prompts[1].contains("Проверка"))
        assertTrue(prompts[1].contains("умножение — «·»"))
        assertTrue(prompts[2].contains("пяти заданий"))
        assertTrue(prompts[2].contains("варианты А, Б, В"))
        assertTrue(prompts[2].contains("Не показывай ответы"))
        val formatted = modes.map { StudyAssistantQa.formatAnswer(it, "Пример") }
        assertEquals(3, formatted.toSet().size)
        assertTrue(formatted[0].startsWith("Объяснение:"))
        assertTrue(formatted[1].startsWith("Пошаговый разбор:"))
        assertTrue(formatted[2].startsWith("Мини-тест:"))
    }
}
