package com.ivan.ai.llm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Exercises the IVM1/AES-GCM storage contract on Android without invoking the
 * production LocalMemoryStore persistent path or its fixed production alias.
 *
 * Both the file and every Keystore alias are owned by this test APK and removed
 * in @After, including when an assertion fails.
 */
@RunWith(AndroidJUnit4::class)
class LocalMemoryStoreInstrumentedTest {
    private val instrumentationContext: Context
        get() = InstrumentationRegistry.getInstrumentation().context

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testDirectory: File by lazy {
        File(instrumentationContext.noBackupFilesDir, "local-memory-store-instrumented")
    }

    private val aliases = linkedSetOf<String>()

    @After
    fun cleanupTestStorageAndKeys() {
        val cleanupErrors = mutableListOf<Throwable>()
        // Attempt every key deletion independently; one failure must not skip file cleanup.
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
            .onSuccess { keyStore ->
                aliases.forEach { alias ->
                    runCatching {
                        check(alias.startsWith(TEST_KEY_PREFIX)) {
                            "Refusing to delete a non-test Keystore alias."
                        }
                        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
                    }.onFailure { cleanupErrors.add(it) }
                }
                runCatching {
                    keyStore.load(null)
                    aliases.forEach { alias -> check(!keyStore.containsAlias(alias)) }
                }.onFailure { cleanupErrors.add(it) }
            }
            .onFailure { cleanupErrors.add(it) }

        // File cleanup is attempted even if Keystore cleanup failed.
        runCatching {
            if (testDirectory.exists()) check(testDirectory.deleteRecursively())
            check(!testDirectory.exists()) { "Test storage directory was not removed." }
        }.onFailure { cleanupErrors.add(it) }

        if (cleanupErrors.isNotEmpty()) {
            val failure = AssertionError("Isolated Android memory test cleanup failed.")
            cleanupErrors.forEach(failure::addSuppressed)
            throw failure
        }
    }

    @Test
    fun isolatedStorePersistsAuthenticatesRejectsCorruptionAndPreservesOldFileOnWriteFailure() {
        // Fail closed before touching files or Keystore if this is not the test APK sandbox.
        assertNotEquals(targetContext.packageName, instrumentationContext.packageName)
        assertNotEquals(
            targetContext.noBackupFilesDir.canonicalFile,
            instrumentationContext.noBackupFilesDir.canonicalFile
        )

        val store = newStore()
        val originalEntries = listOf("Пользователя зовут Тест", "Собаку зовут Рекс")

        // Save, destroy the store object, then recreate it against the same isolated
        // directory and alias. This checks persistence rather than in-memory state.
        store.write(originalEntries)
        val savedEnvelope = store.file.readBytes()
        assertEquals(MAGIC, savedEnvelope.copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertTrue(savedEnvelope.size > MAGIC_BYTES + IV_BYTES + GCM_TAG_BYTES)
        assertEquals(IV_BYTES, savedEnvelope.copyOfRange(MAGIC_BYTES, MAGIC_BYTES + IV_BYTES).size)

        val recreatedStore = newStore(store.keyAlias)
        assertEquals(originalEntries, recreatedStore.read())
        assertArrayEquals(savedEnvelope, recreatedStore.file.readBytes())

        // A malformed/truncated file must fail closed to an empty context.
        recreatedStore.file.writeBytes(byteArrayOf(0x49, 0x56, 0x4d, 0x31, 0x01))
        assertTrue(recreatedStore.readOrEmpty().isEmpty())

        // Restore a valid file, then prove a different test key cannot decrypt it.
        recreatedStore.write(originalEntries)
        val wrongKeyAlias = newTestAlias()
        createKey(wrongKeyAlias)
        try {
            val wrongKeyStore = TestLocalMemoryStore(testDirectory, wrongKeyAlias)
            var rejected = false
            try {
                wrongKeyStore.read()
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("AES-GCM must reject ciphertext encrypted by another key.", rejected)
        } finally {
            // @After remains the authoritative cleanup path.
        }

        // Inject a failure after the temporary file is fully written but before
        // replacement. The prior committed ciphertext must remain byte-for-byte intact.
        val beforeFailedWrite = recreatedStore.file.readBytes()
        var writeFailed = false
        try {
            recreatedStore.write(listOf("Эта запись не должна заменить старую")) {
                throw IllegalStateException("Injected pre-commit failure")
            }
        } catch (_: IllegalStateException) {
            writeFailed = true
        }
        assertTrue(writeFailed)
        assertArrayEquals(beforeFailedWrite, recreatedStore.file.readBytes())
        assertEquals(originalEntries, newStore(store.keyAlias).read())
        assertFalse(recreatedStore.temporaryFile.exists())
    }

    private fun newStore(existingAlias: String? = null): TestLocalMemoryStore {
        val alias = existingAlias ?: newTestAlias()
        if (existingAlias == null) createKey(alias)
        testDirectory.mkdirs()
        return TestLocalMemoryStore(testDirectory, alias)
    }

    private fun newTestAlias(): String {
        val alias = TEST_KEY_PREFIX + UUID.randomUUID().toString().replace("-", "")
        aliases += alias
        return alias
    }

    private fun createKey(alias: String): SecretKey {
        check(alias.startsWith(TEST_KEY_PREFIX))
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
        return generator.generateKey()
    }

    private class TestLocalMemoryStore(
        directory: File,
        val keyAlias: String
    ) {
        val file = File(directory, "ivan_memory_test.enc")
        val temporaryFile = File(directory, "ivan_memory_test.enc.tmp")

        fun write(entries: List<String>, beforeCommit: () -> Unit = {}) {
            val json = JSONArray().apply { entries.forEach { put(it) } }.toString()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, existingOrCreateKey())
            val ciphertext = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
            val envelope = MAGIC.toByteArray(Charsets.US_ASCII) + cipher.iv + ciphertext

            try {
                FileOutputStream(temporaryFile).use { output ->
                    output.write(envelope)
                    output.fd.sync()
                }
                beforeCommit()
                try {
                    Files.move(
                        temporaryFile.toPath(),
                        file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(
                        temporaryFile.toPath(),
                        file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
            } finally {
                if (temporaryFile.exists()) {
                    check(temporaryFile.delete()) { "Test temporary file cleanup failed." }
                }
            }
        }

        fun readOrEmpty(): List<String> = try {
            read()
        } catch (_: Exception) {
            emptyList()
        }

        fun read(): List<String> {
            val bytes = file.readBytes()
            require(bytes.size > MAGIC_BYTES + IV_BYTES + GCM_TAG_BYTES) { "Incomplete IVM1 envelope." }
            require(bytes.copyOfRange(0, MAGIC_BYTES).toString(Charsets.US_ASCII) == MAGIC) {
                "Invalid IVM1 magic."
            }
            val iv = bytes.copyOfRange(MAGIC_BYTES, MAGIC_BYTES + IV_BYTES)
            val encrypted = bytes.copyOfRange(MAGIC_BYTES + IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                existingKey(),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            val json = cipher.doFinal(encrypted).toString(Charsets.UTF_8)
            val array = JSONArray(json)
            return List(array.length()) { index -> array.getString(index) }
        }

        private fun existingOrCreateKey(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
            return createKeyForStore(keyAlias)
        }

        private fun existingKey(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return keyStore.getKey(keyAlias, null) as? SecretKey
                ?: throw IllegalStateException("Test Keystore key is missing.")
        }

        private fun createKeyForStore(alias: String): SecretKey {
            check(alias.startsWith(TEST_KEY_PREFIX))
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
            return generator.generateKey()
        }
    }

    private companion object {
        const val TEST_KEY_PREFIX = "ivan_memory_test_"
        const val MAGIC = "IVM1"
        const val MAGIC_BYTES = 4
        const val IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val GCM_TAG_BYTES = 16
    }
}
