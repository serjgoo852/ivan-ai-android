package com.ivan.ai.llm

import android.content.Context
import java.io.File
import java.security.MessageDigest
import android.util.Log

object GemmaModelStore {
    private const val TAG = "GemmaModelStore"
    const val MODEL_FILE_NAME = "gemma-4-E2B-it.litertlm"
    const val MODEL_SIZE_BYTES = 2_588_147_712L
    const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
    const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm"


    const val MIN_FREE_BYTES = MODEL_SIZE_BYTES + 1_000_000_000L
    private const val HASH_CACHE_SUFFIX = ".sha256.cache"

    @Synchronized
    fun invalidateHashCache(file: File) {
        clearHashCache(file)
    }

    private fun clearHashCache(file: File) {
        val cacheFile = File(file.parentFile, file.name + HASH_CACHE_SUFFIX)
        cacheFile.delete()
        File(cacheFile.parentFile, cacheFile.name + ".tmp").delete()
    }

    fun modelFile(context: Context): File {
        val currentRoot = context.getExternalFilesDir(null) ?: context.filesDir
        val currentDirectory = File(currentRoot, "models")
        if (!currentDirectory.exists()) currentDirectory.mkdirs()
        val currentFile = File(currentDirectory, MODEL_FILE_NAME)

        // applicationId changed from com.ivan.ai to com.ivan.ai.next.
        // On Android versions/devices that still permit access, reuse the old
        // app-specific external-storage location without moving or modifying it.
        val legacyFile = File(
            android.os.Environment.getExternalStorageDirectory(),
            "Android/data/com.ivan.ai/files/models/$MODEL_FILE_NAME"
        )
        if (legacyFile.absolutePath != currentFile.absolutePath &&
            legacyFile.isFile &&
            legacyFile.canRead() &&
            legacyFile.length() == MODEL_SIZE_BYTES
        ) {
            Log.w(TAG, "Using legacy model location after applicationId migration: " + legacyFile.absolutePath)
            return legacyFile
        }

        if (!currentFile.isFile && legacyFile.absolutePath != currentFile.absolutePath) {
            Log.w(
                TAG,
                "Model migration may be required. Android may block access to the old app folder. " +
                    "If the model still exists at " + legacyFile.absolutePath +
                    ", copy it with the device file manager to " + currentFile.absolutePath
            )
        }
        return currentFile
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
     * Reuses a successful SHA-256 result only while file length and mtime still match.
     * Controlled downloads invalidate the cache before replacing the model. Any failed
     * validation also clears it, so a later attempt cannot reuse a result from a failed
     * or partial file. Metadata is checked again immediately before accepting a cache hit.
     */
    @Synchronized
    fun isValid(file: File): Boolean {
        if (!file.isFile) {
            Log.e(TAG, "Model validation failed: file is missing or not regular: " + file.absolutePath)
            clearHashCache(file)
            return false
        }

        val initialLength = file.length()
        val initialModified = file.lastModified()
        if (initialLength != MODEL_SIZE_BYTES || initialModified <= 0L) {
            Log.e(TAG, "Model size/metadata validation failed: actualBytes=" + initialLength + " expectedBytes=" + MODEL_SIZE_BYTES + " lastModified=" + initialModified)
            clearHashCache(file)
            return false
        }

        val cacheFile = File(file.parentFile, file.name + HASH_CACHE_SUFFIX)
        val cached = readHashCache(cacheFile)
        if (cached != null &&
            cached.length == initialLength &&
            cached.lastModified == initialModified &&
            cached.sha256 == MODEL_SHA256
        ) {
            val unchanged = file.isFile &&
                file.length() == initialLength &&
                file.lastModified() == initialModified
            if (unchanged) return true
            clearHashCache(file)
            return false
        }

        val actualHash = runCatching { sha256(file) }.getOrElse {
            Log.e(TAG, "Unable to calculate model SHA-256", it)
            clearHashCache(file)
            return false
        }
        val unchanged = file.isFile &&
            file.length() == initialLength &&
            file.lastModified() == initialModified
        if (!unchanged) {
            Log.e(TAG, "Model file changed during SHA-256 validation")
            clearHashCache(file)
            return false
        }

        if (actualHash == MODEL_SHA256) {
            writeHashCache(cacheFile, initialLength, initialModified, actualHash)
            return true
        }

        Log.e(TAG, "Model SHA-256 mismatch: actual=" + actualHash + " expected=" + MODEL_SHA256)
        clearHashCache(file)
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
        val length = lines[0].toLong()
        val lastModified = lines[1].toLong()
        val hash = lines[2]
        if (length <= 0L || lastModified <= 0L || !hash.matches(Regex("[0-9a-f]{64}"))) {
            return@runCatching null
        }
        HashCache(length, lastModified, hash)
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
