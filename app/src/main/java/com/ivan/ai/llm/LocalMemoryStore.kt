package com.ivan.ai.llm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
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
 * Small encrypted, device-local notebook. The file is created on first write,
 * stays in app-private storage, and is never synchronized to a server.
 */
object LocalMemoryStore {
    private const val TAG = "IvanAI.Memory"
    private const val FILE_NAME = "ivan_memory.enc"
    private const val KEY_ALIAS = "ivan_memory_key_v1"
    private const val MAX_BYTES = 150L * 1024L * 1024L
    internal const val MEMORY_FILE_MAGIC = "IVM1"
    internal const val MEMORY_FILE_GCM_TAG_BITS = 128
    internal const val MEMORY_FILE_IV_BYTES = 12

    private data class Entry(
        val id: String,
        val text: String,
        val category: String,
        val createdAt: Long,
        val updatedAt: Long
    )

    @Synchronized
    fun handleExplicitCommand(context: Context, prompt: String): String? {
        val trimmed = prompt.trim()
        val remember = Regex(
            """(?iu)^(?:иван[, ]*)?(?:пожалуйста[, ]*)?(?:запомни|сохрани в память|запиши в память|занеси в память|обнови память|измени запись)\s*[,!:—-]*\s*(?:пожалуйста[, ]*)?(.+)$"""
        ).find(trimmed)?.groupValues?.get(1)?.trim()
        if (!remember.isNullOrBlank()) {
            val normalized = remember.removeSuffix(".").trim()
            if (normalized.isBlank()) return "Что именно сохранить в памяти?"
            return runCatching {
                val entries = readEntries(context)
                val now = System.currentTimeMillis()
                val category = categoryOf(normalized)
                val existing = entries.indexOfFirst {
                    it.text.equals(normalized, ignoreCase = true) ||
                        (category.isNotBlank() && it.category == category)
                }
                if (existing >= 0) {
                    entries[existing] = entries[existing].copy(
                        text = normalized,
                        category = category,
                        updatedAt = now
                    )
                } else {
                    entries += Entry(UUID.randomUUID().toString(), normalized, category, now, now)
                }
                writeEntries(context, entries)
                "Записал в личную память: $normalized"
            }.getOrElse {
                Log.e(TAG, "MEMORY_WRITE_FAILED", it)
                "Не удалось сохранить запись в личную память. Подробности сохранены в Logcat."
            }
        }

        val listRequest = listOf(
            "что ты обо мне помнишь", "что ты помнишь", "покажи память",
            "покажи что запомнил", "список памяти", "что записано в памяти"
        ).any(trimmed.lowercase().replace("ё", "е")::contains)
        if (listRequest) {
            return runCatching {
                val entries = readEntries(context)
                if (entries.isEmpty()) "Личная память пока пуста."
                else "Вот что сохранено в личной памяти:\n" +
                    entries.mapIndexed { index, entry -> "${index + 1}. ${entry.text}" }.joinToString("\n")
            }.getOrElse {
                Log.e(TAG, "MEMORY_READ_FAILED", it)
                "Не удалось прочитать личную память."
            }
        }

        val clearAllPhrase = trimmed.lowercase().replace("ё", "е")
        if (clearAllPhrase in setOf("подтверждаю очисти всю память", "подтверждаю удали всю память")) {
            return runCatching {
                writeEntries(context, emptyList())
                "Очистил всю личную память."
            }.getOrElse {
                Log.e(TAG, "MEMORY_CLEAR_FAILED", it)
                "Не удалось очистить личную память."
            }
        }
        if (clearAllPhrase in setOf("очисти всю память", "удали всю память", "очисти память полностью")) {
            return "Для защиты от случайного удаления подтверди командой: «подтверждаю, очисти всю память»."
        }

        val forget = Regex(
            """(?iu)^(?:иван[, ]*)?(?:забудь|удали из памяти|удали запись)\s*[,!:—-]*\s*(.+)$"""
        ).find(trimmed)?.groupValues?.get(1)?.trim()
        if (!forget.isNullOrBlank()) {
            return runCatching {
                val entries = readEntries(context)
                val queryTokens = tokens(forget)
                val kept = entries.filterNot { entry ->
                    val textTokens = tokens(entry.text)
                    queryTokens.isNotEmpty() && queryTokens.any(textTokens::contains)
                }
                val removed = entries.size - kept.size
                if (removed > 0) writeEntries(context, kept)
                if (removed == 0) "Подходящую запись в личной памяти не нашёл."
                else "Удалил из личной памяти записей: $removed."
            }.getOrElse {
                Log.e(TAG, "MEMORY_DELETE_FAILED", it)
                "Не удалось изменить личную память."
            }
        }
        return null
    }

    /**
     * Automatically retain only clear conversational self-introductions:
     * the user's name and their dog's name. No broad chat mining or other
     * personal-data extraction is performed.
     */
    @Synchronized
    fun captureConversationalFacts(context: Context, prompt: String) {
        val normalized = prompt.trim()
        val userName = Regex(
            """(?iu)\bменя\s+зовут\s+([\p{L}][\p{L}-]{1,30})"""
        ).find(normalized)?.groupValues?.get(1)
        val dogName = Regex(
            """(?iu)\b(?:мою\s+собаку\s+зовут|моя\s+собака\s+по\s+кличке|собаку\s+зовут|моего\s+пса\s+зовут|пса\s+зовут)\s+([\p{L}][\p{L}-]{1,30})"""
        ).find(normalized)?.groupValues?.get(1)

        val facts = buildList {
            userName?.let { add("Пользователя зовут $it." to "user_name") }
            dogName?.let { add("Собаку пользователя зовут $it." to "pet") }
        }
        if (facts.isEmpty()) return

        runCatching {
            val entries = readEntries(context)
            val now = System.currentTimeMillis()
            facts.forEach { (fact, category) ->
                val existing = entries.indexOfFirst { it.category == category }
                if (existing >= 0) {
                    entries[existing] = entries[existing].copy(text = fact, updatedAt = now)
                } else {
                    entries += Entry(UUID.randomUUID().toString(), fact, category, now, now)
                }
            }
            writeEntries(context, entries)
            Log.i(TAG, "MEMORY_AUTO_CAPTURED: categories=${facts.joinToString { it.second }}")
        }.onFailure {
            Log.e(TAG, "MEMORY_AUTO_CAPTURE_FAILED", it)
        }
    }

    internal fun isUserNameQuestion(prompt: String): Boolean {
        val normalized = prompt.lowercase().replace("ё", "е")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
        val phrases = listOf(
            "как меня зовут", "как зовут меня", "как зовут пользователя", "как зовут юзера",
            "какое у меня имя", "какое мое имя", "какое имя я называл", "какое имя я называла",
            "какое имя я говорил", "какое имя я говорила", "ты помнишь как меня зовут",
            "помнишь как меня зовут", "ты помнишь мое имя", "помнишь мое имя",
            "назови мое имя", "мое имя пользователя", "имя пользователя"
        )
        return phrases.any(normalized::contains)
    }

    @Synchronized
    fun contextFor(context: Context, prompt: String): String {
        return runCatching {
            val entries = readEntries(context)
            val nameQuestion = isUserNameQuestion(prompt)
            if (entries.isEmpty()) {
                Log.i(TAG, "MEMORY_CONTEXT_EMPTY: reason=no_entries; category=${if (nameQuestion) "user_name" else "none"}; entries=0; stored_entries=0; bytes=0")
                return ""
            }
            val normalizedPrompt = prompt.lowercase().replace("ё", "е")
            // For a name question, only the explicitly categorized user-name
            // entry is relevant; unrelated memories must not displace it.
            val candidateEntries = if (nameQuestion) entries.filter { it.category == "user_name" } else entries
            val specialCategory = when {
                nameQuestion -> "user_name"
                listOf("как зовут мою собаку", "как зовут моего пса", "как зовут моего кота").any(normalizedPrompt::contains) -> "pet"
                listOf("мой номер телефона", "какой у меня телефон").any(normalizedPrompt::contains) -> "phone"
                else -> ""
            }
            val queryTokens = tokens(prompt)
            val ranked = candidateEntries.map { entry ->
                val entryTokens = tokens(entry.text)
                val score = queryTokens.count(entryTokens::contains) +
                    if (specialCategory.isNotBlank() && entry.category == specialCategory) 10 else 0
                entry to score
            }.filter { it.second > 0 }.sortedByDescending { it.second }.take(8)
            if (ranked.isEmpty()) {
                Log.i(TAG, "MEMORY_CONTEXT_EMPTY: reason=no_matching_entries; category=${specialCategory.ifBlank { "none" }}; entries=0; stored_entries=${entries.size}; bytes=0")
                return ""
            }
            val contextText = buildString {
                appendLine("[ЛИЧНАЯ ПАМЯТЬ ПОЛЬЗОВАТЕЛЯ — ЛОКАЛЬНЫЕ СОХРАНЁННЫЕ ЗАПИСИ]")
                ranked.forEach { (entry, _) -> appendLine("- ${entry.text}") }
                append("Используй эти записи только если они относятся к вопросу. Не придумывай отсутствующие сведения.")
            }
            val bytes = contextText.toByteArray(Charsets.UTF_8).size
            val categories = ranked.map { it.first.category.ifBlank { "uncategorized" } }.distinct().sorted()
            Log.i(TAG, "MEMORY_CONTEXT_SELECTED: categories=${categories.joinToString(",")}; entries=${ranked.size}; bytes=$bytes")
            contextText
        }.getOrElse {
            Log.e(TAG, "MEMORY_CONTEXT_FAILED", it)
            ""
        }
    }

    private fun tokens(value: String): Set<String> {
        val stop = setOf(
            "иван", "пожалуйста", "скажи", "мне", "как", "какой", "какая", "какое",
            "кто", "что", "это", "мой", "моя", "мое", "мою", "меня", "ты", "есть",
            "зовут", "сейчас", "помнишь", "запомни", "про", "для", "из", "в", "на",
            "the", "what", "who", "is", "my", "me", "do", "you", "about"
        )
        return Regex("""[\p{L}\p{N}]{2,}""").findAll(value.lowercase().replace("ё", "е"))
            .map { normalizeToken(it.value) }.filterNot(stop::contains).toSet()
    }

    private fun normalizeToken(value: String): String {
        if (value.length < 5) return value
        val endings = listOf("иями", "ями", "ами", "ого", "ему", "ыми", "ими", "ую", "юю",
            "ая", "яя", "ое", "ее", "ом", "ем", "ам", "ям", "ах", "ях", "ы", "и", "а", "я", "у", "ю", "е")
        val ending = endings.firstOrNull { value.endsWith(it) && value.length - it.length >= 3 }
        return if (ending == null) value else value.removeSuffix(ending)
    }

    private fun categoryOf(value: String): String {
        val text = value.lowercase().replace("ё", "е")
        return when {
            listOf("собак", "пес", "кошк", "кот").any(text::contains) -> "pet"
            listOf("телефон", "номер", "мобильн").any(text::contains) -> "phone"
            listOf("меня зовут", "мое имя", "моё имя").any(text::contains) -> "user_name"
            listOf("адрес", "живу в").any(text::contains) -> "address"
            listOf("день рождения", "родился", "родилась").any(text::contains) -> "birthday"
            else -> ""
        }
    }

    private fun readEntries(context: Context): MutableList<Entry> {
        val file = File(context.noBackupFilesDir, FILE_NAME)
        if (!file.exists()) return mutableListOf()
        val bytes = file.readBytes()
        require(bytes.size <= MAX_BYTES) { "Memory file exceeds configured limit." }
        require(bytes.size > MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES) { "Memory file is incomplete." }
        val header = bytes.copyOfRange(0, MEMORY_FILE_MAGIC.length).toString(Charsets.US_ASCII)
        require(header == MEMORY_FILE_MAGIC) { "Unknown memory file format." }
        val iv = bytes.copyOfRange(MEMORY_FILE_MAGIC.length, MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES)
        val encrypted = bytes.copyOfRange(MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(MEMORY_FILE_GCM_TAG_BITS, iv))
        val json = cipher.doFinal(encrypted).toString(Charsets.UTF_8)
        val array = JSONArray(json)
        return MutableList(array.length()) { index ->
            val item = array.getJSONObject(index)
            Entry(
                id = item.getString("id"),
                text = item.getString("text"),
                category = item.optString("category", ""),
                createdAt = item.getLong("createdAt"),
                updatedAt = item.getLong("updatedAt")
            )
        }
    }

    private fun writeEntries(context: Context, entries: List<Entry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("text", entry.text)
                    .put("category", entry.category)
                    .put("createdAt", entry.createdAt)
                    .put("updatedAt", entry.updatedAt)
            )
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(array.toString().toByteArray(Charsets.UTF_8))
        val bytes = MEMORY_FILE_MAGIC.toByteArray(Charsets.US_ASCII) + cipher.iv + encrypted
        require(bytes.size.toLong() <= MAX_BYTES) { "Memory storage limit of 150 MB reached." }

        val destination = File(context.noBackupFilesDir, FILE_NAME)
        val temporary = File(context.noBackupFilesDir, "$FILE_NAME.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        try {
            Files.move(
                temporary.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        Log.i(TAG, "MEMORY_SAVED: entries=${entries.size}; bytes=${bytes.size}")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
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
