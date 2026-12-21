package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaProviderMemoryMatcherTest {
    @Test fun recognizesStoredUserNameMemoryLine() {
        listOf(
            "- Пользователя зовут Сергей.",
            "  - Пользователя   зовут   Сергей",
            "- Пользователя зовут Иван."
        ).forEach { assertTrue("Expected user-name memory match", containsUserNameMemory(it)) }
    }

    @Test fun recognizesEnglishStoredUserNameMemory() {
        listOf(
            "- The user's name is Alex.",
            "- User's name is Morgan."
        ).forEach { assertTrue("Expected English user-name memory match", containsUserNameMemory(it)) }
    }

    @Test fun recognizesSavedPetMemoryForSystemInstructionPriority() {
        listOf(
            "- Питомца пользователя зовут Рекс.",
            "- Мою собаку зовут Бим.",
            "- My dog's name is Rex."
        ).forEach { assertTrue("Expected pet-memory match", containsPetMemory(it)) }
    }

    @Test fun recognizesCurrentPhoneMemoryForSystemInstructionPriority() {
        assertTrue(containsPhoneMemory("- Номер телефона пользователя: +7 999 123-45-67"))
        assertTrue(containsPhoneMemory("- My phone number is +1 415 555 0123"))
        assertFalse(containsPhoneMemory("- Пользователь любит велосипед."))
    }

    @Test fun rejectsUnrelatedMemoryAndEmptyContext() {
        listOf(
            "",
            "- Пользователь живёт в городе.",
            "- Собаку пользователя зовут Рекс.",
            "Пользователя зовут"
        ).forEach { assertFalse("Unexpected user-name memory match", containsUserNameMemory(it)) }
    }

    @Test fun changedPersistentMemoryRevisionForcesSessionRefresh() {
        assertTrue(
            shouldResetMemorySession(
                "sha256:old",
                "sha256:new",
                "same visible context",
                "same visible context"
            )
        )
        assertFalse(
            shouldResetMemorySession(
                "sha256:same",
                "sha256:same",
                "same visible context",
                "same visible context"
            )
        )
    }

    @Test fun unavailableRevisionFallsBackToComparingContextContent() {
        assertTrue(shouldResetMemorySession(null, null, "", "Пользователя зовут Сергей."))
        assertFalse(shouldResetMemorySession(null, null, "Пользователя зовут Сергей.", "Пользователя зовут Сергей."))
    }

    @Test fun retrievedMemoryIsInsertedBeforeTheOriginalQuestionWithoutRewritingIt() {
        val originalQuestion = "Где хранится мой велосипед?"
        val prompt = "[ОНЛАЙН-КОНТЕКСТ]\nПроверенный источник\n[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]\n$originalQuestion"
        val enriched = appendRetrievedMemory(prompt, "[ДОПОЛНИТЕЛЬНЫЕ ЗАПИСИ]\nВелосипед хранится в гараже.")

        assertTrue(enriched.indexOf("Велосипед хранится в гараже.") < enriched.indexOf("[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]"))
        assertTrue(enriched.endsWith(originalQuestion))
        assertEquals(1, Regex("\\\\[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]").findAll(enriched).count())
    }

}
