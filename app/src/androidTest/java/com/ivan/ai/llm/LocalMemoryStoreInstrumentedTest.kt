package com.ivan.ai.llm

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Android-only checks use the instrumentation APK's private directory and a
 * unique temporary Keystore alias. The production app's ivan_memory.enc file
 * and ivan_memory_key_v1 alias are never opened, overwritten, or deleted.
 */
class LocalMemoryStoreInstrumentedTest {

    @Test
    fun isolatedAndroidMemoryContextAndKeystoreEnvelopeRoundTrip() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext

        // Fail closed: never run the storage portion if Android gives us the
        // target app context instead of the instrumentation APK context.
        assertNotEquals(targetContext.packageName, testContext.packageName)
        val testDirectory = testContext.noBackupFilesDir
        val targetDirectory = targetContext.noBackupFilesDir
        assertNotEquals(
            targetDirectory.canonicalFile,
            testDirectory.canonicalFile
        )

        val productionNamedFileInTestSandbox = File(testDirectory, "ivan_memory.enc")
        val productionNamedTempInTestSandbox = File(testDirectory, "ivan_memory.enc.tmp")
        val envelopeFile = File(testDirectory, "memory-envelope-${UUID.randomUUID()}.bin")
        val alias = "ivan_memory_test_${UUID.randomUUID().toString().replace("-", "")}"
        val keyStore = KeyStore.getInstance("AndroidKeyStore")

        // Clean only the instrumentation APK's own sandbox before the test.
        productionNamedFileInTestSandbox.delete()
        productionNamedTempInTestSandbox.delete()

        try {
            val emptyContext = LocalMemoryStore.prepareRequestContext(
                testContext,
                "Как меня зовут?"
            )
            assertEquals("", emptyContext.stableContext)
            assertEquals("", emptyContext.retrievedContext)
            assertEquals("missing", emptyContext.revision)
            assertEquals("", LocalMemoryStore.contextFor(testContext, "Как меня зовут?"))
            assertFalse(productionNamedFileInTestSandbox.exists())

            keyStore.load(null)
            val generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            val key = generator.generateKey()
            val plaintext = """[{"id":"instrumented-test","text":"Пользователя зовут Тест","category":"user_name","createdAt":1,"updatedAt":1}]"""
                .toByteArray(Charsets.UTF_8)

            val encrypt = Cipher.getInstance("AES/GCM/NoPadding")
            encrypt.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = encrypt.doFinal(plaintext)
            val envelope = "IVM1".toByteArray(Charsets.US_ASCII) + encrypt.iv + encrypted
            envelopeFile.writeBytes(envelope)

            val stored = envelopeFile.readBytes()
            assertEquals("IVM1", stored.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            assertTrue(stored.size > 4 + 12 + 16)

            val iv = stored.copyOfRange(4, 16)
            val ciphertext = stored.copyOfRange(16, stored.size)
            val decrypt = Cipher.getInstance("AES/GCM/NoPadding")
            decrypt.init(
                Cipher.DECRYPT_MODE,
                keyStore.getKey(alias, null),
                GCMParameterSpec(128, iv)
            )
            assertArrayEquals(plaintext, decrypt.doFinal(ciphertext))
            assertTrue(LocalMemoryStore.memoryContentRevision(stored).startsWith("sha256:"))
            assertFalse(productionNamedFileInTestSandbox.exists())
        } finally {
            // Mandatory cleanup: remove only test-owned files and the unique
            // alias created by this test. Never delete the production alias.
            envelopeFile.delete()
            productionNamedFileInTestSandbox.delete()
            productionNamedTempInTestSandbox.delete()
            keyStore.load(null)
            keyStore.deleteEntry(alias)
            keyStore.load(null)
            assertFalse(keyStore.containsAlias(alias))
            assertFalse(envelopeFile.exists())
            assertFalse(productionNamedFileInTestSandbox.exists())
            assertFalse(productionNamedTempInTestSandbox.exists())
        }
    }
}
