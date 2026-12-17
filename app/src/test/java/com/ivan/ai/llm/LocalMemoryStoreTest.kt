package com.ivan.ai.llm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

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
    @Test fun legacyEncryptedMemoryEnvelopeRoundTrips() {
        val key = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        val iv = ByteArray(LocalMemoryStore.MEMORY_FILE_IV_BYTES).also(SecureRandom()::nextBytes)
        val plaintext = """[{"id":"legacy-id","text":"Пользователя зовут Сергей.","category":"user_name","createdAt":1,"updatedAt":1}]"""
            .toByteArray(Charsets.UTF_8)

        val encrypt = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS, iv))
        }
        val legacyBytes = LocalMemoryStore.MEMORY_FILE_MAGIC.toByteArray(Charsets.US_ASCII) +
            iv + encrypt.doFinal(plaintext)

        val header = legacyBytes.copyOfRange(0, LocalMemoryStore.MEMORY_FILE_MAGIC.length)
            .toString(Charsets.US_ASCII)
        assertEquals("IVM1", header)
        val storedIv = legacyBytes.copyOfRange(
            LocalMemoryStore.MEMORY_FILE_MAGIC.length,
            LocalMemoryStore.MEMORY_FILE_MAGIC.length + LocalMemoryStore.MEMORY_FILE_IV_BYTES
        )
        val ciphertext = legacyBytes.copyOfRange(
            LocalMemoryStore.MEMORY_FILE_MAGIC.length + LocalMemoryStore.MEMORY_FILE_IV_BYTES,
            legacyBytes.size
        )
        val decrypt = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS, storedIv))
        }
        assertArrayEquals(plaintext, decrypt.doFinal(ciphertext))
    }

}
