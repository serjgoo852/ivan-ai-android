package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMemoryStoreTest {
    @Test fun recognizesCommonUserNameQuestions() {
        listOf(
            "Как меня зовут?", "Как зовут пользователя?", "Как зовут меня?",
            "Какое у меня имя?", "Какое моё имя?", "Какое имя я называл?",
            "Какое имя я называла?", "Ты помнишь, как меня зовут?",
            "Помнишь моё имя?", "Назови моё имя", "Имя пользователя?"
        ).forEach { prompt ->
            assertTrue("Expected name question: $prompt", LocalMemoryStore.isUserNameQuestion(prompt))
        }
    }

    @Test fun doesNotClassifyUnrelatedPromptsAsNameQuestions() {
        listOf("Придумай имя для проекта", "Как назвать собаку?", "Каково значение имени Иван?")
            .forEach { prompt ->
                assertFalse("Unexpected name-question match: $prompt", LocalMemoryStore.isUserNameQuestion(prompt))
            }
    }

    @Test fun encryptedMemoryEnvelopeConstantsRemainCompatible() {
        assertEquals("IVM1", LocalMemoryStore.MEMORY_FILE_MAGIC)
        assertEquals(12, LocalMemoryStore.MEMORY_FILE_IV_BYTES)
        assertEquals(128, LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS)
    }
}
