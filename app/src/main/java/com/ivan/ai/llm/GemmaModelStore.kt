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

    fun isValid(file: File): Boolean =
        file.isFile && file.length() == MODEL_SIZE_BYTES &&
            runCatching { sha256(file) == MODEL_SHA256 }.getOrDefault(false)
}
