package com.ivan.ai.llm

import android.content.Context
import java.io.File
import java.security.MessageDigest

object GemmaModelStore {
    const val MODEL_FILE_NAME = "gemma-4-E2B-it.litertlm"
    const val MODEL_SIZE_BYTES = 2_588_147_712L
    const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
    const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"

    // Previous Gemma 4 E4B IT configuration (rollback reference):
    // const val MODEL_FILE_NAME = "gemma-4-E4B-it.litertlm"
    // const val MODEL_SIZE_BYTES = 3_659_530_240L
    // const val MODEL_SHA256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0"
    // const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/28299f30ee4d43294517a4ac93abd6163412f07f/gemma-4-E4B-it.litertlm"

    const val MIN_FREE_BYTES = MODEL_SIZE_BYTES + 1_000_000_000L
    private const val HASH_CACHE_SUFFIX = ".sha256.cache"

    @Synchronized
    fun invalidateHashCache(file: File) {
        val cacheFile = File(file.parentFile, file.name + HASH_CACHE_SUFFIX)
        cacheFile.delete()
        File(cacheFile.parentFile, cacheFile.name + ".tmp").delete()
    }

    fun modelFile(context: Context): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        val directory = File(root, "models")
        if (!directory.exists()) directory.mkdirs()
        return File(directory, MODEL_FILE_NAME)
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Reuses a successful SHA-256 result only while both file length and mtime match.
     * A new download or ordinary file modification changes these values and forces a
     * complete hash. If metadata is unavailable or changes during hashing, no cache
     * entry is trusted or written.
     */
    @Synchronized
    fun isValid(file: File): Boolean {
        if (!file.isFile) return false
        val initialLength = file.length()
        val initialModified = file.lastModified()
        if (initialLength != MODEL_SIZE_BYTES) return false

        val cacheFile = File(file.parentFile, file.name + HASH_CACHE_SUFFIX)
        if (initialModified > 0L) {
            val cached = readHashCache(cacheFile)
            if (cached != null &&
                cached.length == initialLength &&
                cached.lastModified == initialModified &&
                cached.sha256 == MODEL_SHA256
            ) {
                return true
            }
        }

        val actualHash = runCatching { sha256(file) }.getOrNull() ?: return false
        val unchanged = file.isFile &&
            file.length() == initialLength &&
            file.lastModified() == initialModified
        if (!unchanged) {
            cacheFile.delete()
            return false
        }

        if (actualHash == MODEL_SHA256) {
            if (initialModified > 0L) {
                writeHashCache(cacheFile, initialLength, initialModified, actualHash)
            } else {
                cacheFile.delete()
            }
            return true
        }

        cacheFile.delete()
        return false
    }

    private data class HashCache(
        val length: Long,
        val lastModified: Long,
        val sha256: String
    )

    private fun readHashCache(file: File): HashCache? = runCatching {
        val lines = file.readLines(Charsets.UTF_8)
        if (lines.size != 3) return@runCatching null
        HashCache(
            length = lines[0].toLong(),
            lastModified = lines[1].toLong(),
            sha256 = lines[2]
        )
    }.getOrNull()

    private fun writeHashCache(file: File, length: Long, lastModified: Long, hash: String) {
        runCatching {
            val temporary = File(file.parentFile, file.name + ".tmp")
            temporary.writeText("$length\n$lastModified\n$hash\n", Charsets.UTF_8)
            if (file.exists() && !file.delete()) {
                temporary.delete()
                return
            }
            if (!temporary.renameTo(file)) temporary.delete()
        }
    }
}
