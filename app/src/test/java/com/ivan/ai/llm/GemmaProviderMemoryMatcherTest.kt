package com.ivan.ai.llm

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
}
