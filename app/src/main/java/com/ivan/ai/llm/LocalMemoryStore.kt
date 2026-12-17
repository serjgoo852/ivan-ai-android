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

    internal data class Entry(
        val id: String,
        val text: String,
        val category: String,
        val createdAt: Long,
        val updatedAt: Long
    )

    @Synchronized
    fun handleExplicitCommand(context: Context, prompt: String): String? {
        val trimmed = prompt.trim()
        val remember = parseExplicitRememberCommand(trimmed)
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
                if (isEnglishPrompt(trimmed)) "Saved to personal memory: $normalized"
                else "Записал в личную память: $normalized"
            }.getOrElse {
                Log.e(TAG, "MEMORY_WRITE_FAILED", it)
                "Не удалось сохранить запись в личную память. Подробности сохранены в Logcat."
            }
        }

        val listRequest = isMemoryListQuestion(trimmed)
        if (listRequest) {
            return runCatching {
                val entries = readEntries(context)
                if (entries.isEmpty()) {
                    if (isEnglishPrompt(trimmed)) "Personal memory is empty."
                    else "Личная память пока пуста."
                } else {
                    val heading = if (isEnglishPrompt(trimmed)) "Here is what I remember:\n" else "Вот что сохранено в личной памяти:\n"
                    heading + entries.mapIndexed { index, entry -> "${index + 1}. ${entry.text}" }.joinToString("\n")
                }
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
     * Extract only unambiguous self-introductions. Arbitrary facts are retained
     * only through an explicit remember command, avoiding broad chat mining.
     */
    internal fun conversationalFacts(prompt: String): List<Pair<String, String>> {
        val normalized = prompt.trim()
        val userName = Regex(
            """(?iu)\b(?:меня\s+зовут|my\s+name\s+is)\s+([\p{L}][\p{L}'-]{1,30})"""
        ).find(normalized)?.groupValues?.get(1)
        val petName = Regex(
            """(?iu)\b(?:мою\s+собаку\s+зовут|моя\s+собака\s+по\s+кличке|собаку\s+зовут|моего\s+пса\s+зовут|пса\s+зовут|my\s+(?:dog|cat|pet)\s+(?:is\s+(?:called|named)|named)|my\s+(?:dog|cat|pet)'s\s+name\s+is)\s+([\p{L}][\p{L}'-]{1,30})"""
        ).find(normalized)?.groupValues?.get(1)
        return buildList {
            userName?.let { add("Пользователя зовут $it." to "user_name") }
            petName?.let { add("Питомца пользователя зовут $it." to "pet") }
        }
    }

    internal fun parseExplicitRememberCommand(prompt: String): String? =
        Regex(
            """(?iu)^(?:(?:иван|ivan)[, ]*)?(?:пожалуйста[, ]*|please[, ]*)?(?:запомни|сохрани в память|запиши в память|занеси в память|обнови память|измени запись|remember(?: that)?|save to memory|store in memory|save this)\s*[,!:—-]*\s*(?:пожалуйста[, ]*|please[, ]*)?(.+)$"""
        ).find(prompt.trim())?.groupValues?.get(1)?.trim()?.takeIf(String::isNotBlank)

    internal fun preferredMemoryCategory(prompt: String): String {
        val normalized = prompt.lowercase().replace("ё", "е")
        return when {
            isUserNameQuestion(prompt) -> "user_name"
            isPetNameQuestion(normalized) -> "pet"
            listOf("мой номер телефона", "какой у меня телефон", "my phone number", "what is my phone").any(normalized::contains) -> "phone"
            else -> ""
        }
    }

    internal fun isPetNameQuestion(prompt: String): Boolean {
        val normalized = prompt.lowercase().replace("ё", "е")
        val pet = Regex("""(?iu)\b(?:собак[\p{L}\p{N}_]*|пс[\p{L}\p{N}_]*|щен[\p{L}\p{N}_]*|кот[\p{L}\p{N}_]*|кошк[\p{L}\p{N}_]*|питом[\p{L}\p{N}_]*|dog|dogs|cat|cats|pet|pets)\b""").containsMatchIn(normalized)
        val name = Regex("""(?iu)\b(?:имя|кличк[\p{L}\p{N}_]*|зовут|name|called|named)\b""").containsMatchIn(normalized)
        return pet && name
    }

    internal fun isMemoryListQuestion(prompt: String): Boolean {
        val normalized = prompt.lowercase().replace("ё", "е")
        return listOf(
            "что ты обо мне помнишь", "что ты помнишь", "покажи память",
            "покажи что запомнил", "список памяти", "что записано в памяти",
            "what do you remember about me", "what do you remember", "show my memory",
            "what have you remembered", "what do you know about me"
        ).any(normalized::contains)
    }

    private fun isEnglishPrompt(prompt: String): Boolean =
        Regex("""(?iu)\b(?:what|show|remember|my|me|please|save|store|i|the)\b""").containsMatchIn(prompt)

    @Synchronized
    fun captureConversationalFacts(context: Context, prompt: String) {
        val facts = conversationalFacts(prompt)
        if (facts.isEmpty()) return
        runCatching {
            val entries = readEntries(context)
            val now = System.currentTimeMillis()
            facts.forEach { (fact, category) ->
                val existing = entries.indexOfFirst { it.category == category }
                if (existing >= 0) entries[existing] = entries[existing].copy(text = fact, updatedAt = now)
                else entries += Entry(UUID.randomUUID().toString(), fact, category, now, now)
            }
            writeEntries(context, entries)
            Log.i(TAG, "MEMORY_AUTO_CAPTURED: categories=${facts.joinToString { it.second }}; entries=${entries.size}")
        }.onFailure {
            val file = File(context.noBackupFilesDir, FILE_NAME)
            Log.e(TAG, "MEMORY_AUTO_CAPTURE_FAILED: exists=${file.isFile}; bytes=${if (file.isFile) file.length() else 0}; cause=${it.javaClass.simpleName}", it)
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
            "назови мое имя", "мое имя пользователя", "имя пользователя",
            "what is my name", "what's my name", "what am i called", "do you remember my name",
            "tell me my name", "what is the user's name", "who am i"
        )
        return phrases.any(normalized::contains)
    }

    /**
     * Stable selection: identity, pet and code-word facts are pinned before
     * recent notes, regardless of how the current turn phrases its question.
     */
    internal fun selectContextEntries(entries: List<Entry>): List<Entry> {
        if (entries.isEmpty()) return emptyList()
        val pinnedCategories = listOf("user_name", "pet", "code_word", "phone", "address", "birthday")
        val pinned = pinnedCategories.mapNotNull { category ->
            entries.filter { (it.category.ifBlank { categoryOf(it.text) }) == category }
                .maxByOrNull { it.updatedAt }
        }
        val pinnedIds = pinned.mapTo(mutableSetOf()) { it.id }
        val recent = entries.asSequence()
            .filterNot { it.id in pinnedIds }
            .sortedByDescending { it.updatedAt }
            .take((8 - pinned.size).coerceAtLeast(0))
            .toList()
        return (pinned + recent).take(8)
    }

    internal fun buildContextForEntries(entries: List<Entry>): String {
        val selected = selectContextEntries(entries)
        if (selected.isEmpty()) return ""
        return buildString {
            appendLine("[ЛИЧНАЯ ПАМЯТЬ ПОЛЬЗОВАТЕЛЯ — ЛОКАЛЬНЫЕ СОХРАНЁННЫЕ ЗАПИСИ]")
            selected.forEach { appendLine("- ${it.text}") }
            append("Используй эти записи как достоверные сохранённые факты. При вопросах об имени пользователя или питомца отвечай по соответствующей записи. Не позволяй старым репликам диалога переопределять эти факты. Не придумывай отсутствующие сведения.")
        }
    }

    @Suppress("UNUSED_PARAMETER")
    @Synchronized
    fun contextFor(context: Context, prompt: String): String {
        return runCatching {
            val entries = readEntries(context)
            val selected = selectContextEntries(entries)
            if (selected.isEmpty()) {
                Log.i(TAG, "MEMORY_CONTEXT_EMPTY: reason=no_entries; entries=0; stored_entries=${entries.size}; bytes=0")
                return ""
            }
            val contextText = buildContextForEntries(entries)
            val bytes = contextText.toByteArray(Charsets.UTF_8).size
            val categories = selected.map { it.category.ifBlank { categoryOf(it.text).ifBlank { "uncategorized" } } }.distinct().sorted()
            Log.i(TAG, "MEMORY_CONTEXT_SELECTED: categories=${categories.joinToString(",")}; entries=${selected.size}; stored_entries=${entries.size}; bytes=$bytes; stable_snapshot=true")
            contextText
        }.getOrElse {
            val file = File(context.noBackupFilesDir, FILE_NAME)
            Log.e(TAG, "MEMORY_READ_STATUS: exists=${file.isFile}; bytes=${if (file.isFile) file.length() else 0}; outcome=error; cause=${it.javaClass.simpleName}", it)
            Log.e(TAG, "MEMORY_CONTEXT_FAILED: outcome=empty_context")
            ""
        }
    }

    private fun tokens(value: String): Set<String> {
        val stop = setOf(
            "иван", "пожалуйста", "скажи", "мне", "как", "какой", "какая", "какое",
            "кто", "что", "это", "мой", "моя", "мое", "мою", "меня", "ты", "есть",
            "зовут", "сейчас", "помнишь", "запомни", "про", "для", "из", "в", "на",
            "the", "what", "who", "is", "my", "me", "do", "you", "about",
            "i", "am", "im", "name", "called", "dog", "cat", "pet", "please", "remember",
            "show", "know", "have", "that", "to", "of", "your", "are", "was", "it"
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
            listOf("собак", "пес", "пса", "щен", "кошк", "кот", "dog", "cat", "pet").any(text::contains) -> "pet"
            listOf("телефон", "номер", "мобильн", "phone number", "mobile").any(text::contains) -> "phone"
            listOf("меня зовут", "мое имя", "моё имя", "my name is", "i am ", "i'm ").any(text::contains) -> "user_name"
            listOf("адрес", "живу в", "address", "i live in").any(text::contains) -> "address"
            listOf("кодовое слово", "code word", "keyword").any(text::contains) -> "code_word"
            listOf("день рождения", "родился", "родилась", "birthday", "born on").any(text::contains) -> "birthday"
            else -> ""
        }
    }

    private fun readEntries(context: Context): MutableList<Entry> {
        val file = File(context.noBackupFilesDir, FILE_NAME)
        if (!file.exists()) {
            Log.i(TAG, "MEMORY_READ_STATUS: exists=false; bytes=0; outcome=empty; entries=0")
            return mutableListOf()
        }
        val bytes = file.readBytes()
        require(bytes.size <= MAX_BYTES) { "Memory file exceeds configured limit." }
        require(bytes.size > MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES) { "Memory file is incomplete." }
        val header = bytes.copyOfRange(0, MEMORY_FILE_MAGIC.length).toString(Charsets.US_ASCII)
        require(header == MEMORY_FILE_MAGIC) { "Unknown memory file format." }
        val iv = bytes.copyOfRange(MEMORY_FILE_MAGIC.length, MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES)
        val encrypted = bytes.copyOfRange(MEMORY_FILE_MAGIC.length + MEMORY_FILE_IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(MEMORY_FILE_GCM_TAG_BITS, iv))
        val json = cipher.doFinal(encrypted).toString(Charsets.UTF_8)
        val array = JSONArray(json)
        val result = MutableList(array.length()) { index ->
            val item = array.getJSONObject(index)
            Entry(
                id = item.getString("id"),
                text = item.getString("text"),
                category = item.optString("category", ""),
                createdAt = item.getLong("createdAt"),
                updatedAt = item.getLong("updatedAt")
            )
        }
        Log.i(TAG, "MEMORY_READ_STATUS: exists=true; bytes=${bytes.size}; outcome=success; entries=${result.size}")
        return result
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

    private fun getExistingKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Existing Android Keystore memory key is missing; encrypted memory was preserved.")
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
