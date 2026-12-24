package com.ivan.ai.plugins.notes

import org.json.JSONArray
import org.json.JSONObject

data class NoteAttachment(
    val id: String,
    /** Safe basename inside filesDir/notes_attachments; never a URI or arbitrary path. */
    val fileName: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

data class NoteRecord(
    val id: String,
    val title: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
    val tag: String = "",
    val pinned: Boolean = false,
    val reminderAt: Long? = null,
    val attachments: List<NoteAttachment> = emptyList()
)

/**
 * Safe declarative command rule. Actions are a closed allow-list interpreted by
 * the app; imported packages cannot provide or execute code.
 */
data class NotesCommandRule(
    val action: String,
    val prefix: String = "",
    val exact: String = "",
    val stripLeading: List<String> = emptyList()
)

data class NotesCommandConfig(
    val rules: List<NotesCommandRule> = DEFAULT_RULES,
    val sequenceSeparator: String = "и",
    val bareSearchPrefix: String = "найди",
    val exactLookupEnabled: Boolean = true
) {
    companion object {
        val DEFAULT_RULES = listOf(
            NotesCommandRule("save", prefix = "сделай запись в заметках"),
            NotesCommandRule("save", prefix = "добавь заметку"),
            NotesCommandRule("save", prefix = "запиши", stripLeading = listOf("заметку", "заметка")),
            NotesCommandRule("save", prefix = "создай заметку"),
            NotesCommandRule("save", prefix = "заметка"),
            NotesCommandRule("save", prefix = "заметку"),
            NotesCommandRule("search", prefix = "найди заметку"),
            NotesCommandRule("list", exact = "покажи заметки"),
            NotesCommandRule("list", exact = "покажи мои заметки"),
            NotesCommandRule("delete", prefix = "удали заметку")
        )
    }
}

data class NotesPluginMetadata(
    val id: String = NotesPackage.PLUGIN_ID,
    val name: String = "Заметки",
    val version: String = "1.0.0",
    val description: String = "Локальный быстрый блокнот. Заметки хранятся на устройстве.",
    val triggers: List<String> = NotesPackage.DEFAULT_TRIGGERS,
    val cardSchema: String = NotesPackage.CARD_SCHEMA,
    val commandConfig: NotesCommandConfig = NotesCommandConfig(),
    val nameEn: String = "",
    val descriptionEn: String = ""
)

data class NotesPackage(
    val plugin: NotesPluginMetadata,
    val notes: List<NoteRecord>
) {
    fun toJson(): String {
        val rules = JSONArray()
        plugin.commandConfig.rules.forEach { rule ->
            rules.put(JSONObject().apply {
                put("action", rule.action)
                if (rule.prefix.isNotBlank()) put("prefix", rule.prefix)
                if (rule.exact.isNotBlank()) put("exact", rule.exact)
                if (rule.stripLeading.isNotEmpty()) put("stripLeading", JSONArray(rule.stripLeading))
            })
        }
        val metadata = JSONObject()
            .put("id", plugin.id)
            .put("name", plugin.name)
            .put("version", plugin.version)
            .put("description", plugin.description)
            .apply {
                if (plugin.nameEn.isNotBlank()) put("name_en", plugin.nameEn)
                if (plugin.descriptionEn.isNotBlank()) put("description_en", plugin.descriptionEn)
            }
            .put("triggers", JSONArray(plugin.triggers))
            .put("cardSchema", plugin.cardSchema)
            .put("initialData", JSONObject().put("notes", JSONArray()))
            .put("commandRules", rules)
            .put("commandSequence", JSONObject()
                .put("separator", plugin.commandConfig.sequenceSeparator)
                .put("bareSearchPrefix", plugin.commandConfig.bareSearchPrefix))
            .put("exactLookup", JSONObject().put("enabled", plugin.commandConfig.exactLookupEnabled))
        val noteArray = JSONArray()
        notes.forEach { note ->
            noteArray.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("text", note.text)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt)
                    .put("tag", note.tag)
                    .put("pinned", note.pinned)
                    .put("reminderAt", note.reminderAt ?: JSONObject.NULL)
                    .put("attachments", JSONArray().apply {
                        note.attachments.forEach { attachment ->
                            put(JSONObject()
                                .put("id", attachment.id)
                                .put("fileName", attachment.fileName)
                                .put("displayName", attachment.displayName)
                                .put("mimeType", attachment.mimeType)
                                .put("sizeBytes", attachment.sizeBytes))
                        }
                    })
            )
        }
        return JSONObject().put("plugin", metadata).put("notes", noteArray).toString(2)
    }

    companion object {
        const val PLUGIN_ID = "ivan.plugin.notes"
        const val CARD_SCHEMA = "notes.compact.v1"
        const val MAX_PACKAGE_BYTES = 512 * 1024
        const val MAX_NOTES = 2000
        val DEFAULT_TRIGGERS = listOf(
            "запиши <текст>",
            "добавь заметку <текст>",
            "сделай запись в заметках <текст>",
            "найди заметку <запрос>",
            "покажи заметки",
            "удали заметку <id/название>"
        )

        fun parse(json: String): NotesPackage {
            require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES) {
                "JSON-пакет заметок пустой или превышает 512 КиБ."
            }
            val root = JSONObject(json)
            val metadata = root.getJSONObject("plugin")
            val id = metadata.getString("id").trim()
            require(id == PLUGIN_ID) { "Это не пакет плагина «Заметки»." }
            val name = metadata.optString("name", "Заметки").trim().ifBlank { "Заметки" }
            val nameEn = metadata.optString("name_en", metadata.optString("title_en", "")).trim()
            require(name.length <= 80) { "Слишком длинное название плагина." }
            require(nameEn.length <= 80) { "English plugin name is too long." }
            val version = metadata.optString("version", "1.0.0").trim()
            require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Неверная версия пакета." }
            val description = metadata.optString("description", "Локальный быстрый блокнот. Заметки хранятся на устройстве.").trim()
            val descriptionEn = metadata.optString("description_en", "").trim()
            require(description.isNotBlank() && description.length <= 240) { "Неверное описание плагина." }
            require(descriptionEn.length <= 240) { "English plugin description is too long." }
            val schema = metadata.optString("cardSchema", CARD_SCHEMA).trim()
            require(schema == CARD_SCHEMA) { "Неподдерживаемая схема карточки заметок." }
            val triggersJson = metadata.optJSONArray("triggers")
            val triggers = if (triggersJson == null) DEFAULT_TRIGGERS else {
                require(triggersJson.length() in 1..16) { "Неверный список команд плагина." }
                (0 until triggersJson.length()).map { index ->
                    triggersJson.getString(index).trim().also {
                        require(it.isNotBlank() && it.length <= 64) { "Неверная команда плагина." }
                    }
                }
            }

            val rulesJson = metadata.optJSONArray("commandRules")
            val commandRules = if (rulesJson == null) NotesCommandConfig.DEFAULT_RULES else {
                require(rulesJson.length() in 1..24) { "Неверный список правил команд." }
                (0 until rulesJson.length()).map { index ->
                    val item = rulesJson.getJSONObject(index)
                    val action = item.getString("action").trim().lowercase()
                    require(action in setOf("save", "search", "list", "delete")) { "Недопустимое действие команды." }
                    val prefix = item.optString("prefix", "").trim()
                    val exact = item.optString("exact", "").trim()
                    require((prefix.isNotBlank()) xor (exact.isNotBlank())) { "Правило должно содержать prefix или exact." }
                    require(prefix.length <= 64 && exact.length <= 64) { "Слишком длинная команда." }
                    val stripJson = item.optJSONArray("stripLeading")
                    val stripLeading = if (stripJson == null) emptyList() else {
                        require(stripJson.length() <= 8) { "Слишком много вводных слов." }
                        (0 until stripJson.length()).map { n ->
                            stripJson.getString(n).trim().also {
                                require(it.isNotBlank() && it.length <= 32) { "Неверное вводное слово." }
                            }
                        }
                    }
                    require(action == "save" || stripLeading.isEmpty()) { "stripLeading разрешён только для save." }
                    NotesCommandRule(action, prefix, exact, stripLeading)
                }
            }
            val sequenceJson = metadata.optJSONObject("commandSequence")
            val separator = sequenceJson?.optString("separator", "и")?.trim() ?: "и"
            val bareSearchPrefix = sequenceJson?.optString("bareSearchPrefix", "найди")?.trim() ?: "найди"
            require(separator.length in 1..8 && !separator.any { it.isWhitespace() }) { "Неверный разделитель составной команды." }
            require(bareSearchPrefix.length in 1..32) { "Неверный префикс поиска." }
            val exactLookupEnabled = metadata.optJSONObject("exactLookup")?.optBoolean("enabled", true) ?: true
            val commandConfig = NotesCommandConfig(commandRules, separator, bareSearchPrefix, exactLookupEnabled)

            val initialData = metadata.opt("initialData")
            require(initialData == null || initialData == JSONObject.NULL || initialData is JSONObject) {
                "Поле initialData должно быть JSON-объектом."
            }

            val array = root.getJSONArray("notes")
            require(array.length() <= MAX_NOTES) { "В пакете слишком много заметок." }
            val parsed = LinkedHashMap<String, NoteRecord>()
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val noteId = item.getString("id").trim()
                require(noteId.matches(Regex("[A-Za-z0-9._:-]{1,96}"))) { "Неверный id заметки." }
                val text = item.getString("text").trim()
                require(text.isNotBlank() && text.length <= 10000) { "Текст заметки пустой или слишком длинный." }
                val title = item.optString("title", text.lineSequence().first()).trim()
                    .ifBlank { text.lineSequence().first() }.take(80)
                val now = System.currentTimeMillis()
                val createdAt = item.optLong("createdAt", now).coerceAtLeast(1L)
                val updatedAt = item.optLong("updatedAt", createdAt).coerceAtLeast(createdAt)
                val tag = item.optString("tag", "").trim().take(80)
                val pinned = item.optBoolean("pinned", false)
                val reminderAt = if (item.isNull("reminderAt")) null else item.optLong("reminderAt", 0L).takeIf { it > 0L }
                val attachmentArray = item.optJSONArray("attachments")
                val attachments = if (attachmentArray == null) emptyList() else {
                    require(attachmentArray.length() <= 32) { "В заметке слишком много вложений." }
                    (0 until attachmentArray.length()).map { attachmentIndex ->
                        val attachment = attachmentArray.getJSONObject(attachmentIndex)
                        val attachmentId = attachment.getString("id").trim()
                        val fileName = attachment.getString("fileName").trim()
                        require(attachmentId.matches(Regex("[A-Za-z0-9._:-]{1,96}"))) { "Неверный id вложения." }
                        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,160}")) && !fileName.contains("..")) { "Неверное имя файла вложения." }
                        val displayName = attachment.optString("displayName", fileName).trim().take(180).ifBlank { fileName }
                        val mimeType = attachment.optString("mimeType", "application/octet-stream").trim().take(120)
                        val sizeBytes = attachment.optLong("sizeBytes", 0L).coerceAtLeast(0L)
                        NoteAttachment(attachmentId, fileName, displayName, mimeType, sizeBytes)
                    }
                }
                parsed[noteId] = NoteRecord(noteId, title, text, createdAt, updatedAt, tag, pinned, reminderAt, attachments)
            }
            return NotesPackage(
                NotesPluginMetadata(id = id, name = name, version = version, description = description,
                    triggers = triggers, cardSchema = schema, commandConfig = commandConfig,
                    nameEn = nameEn, descriptionEn = descriptionEn),
                parsed.values.sortedByDescending { it.updatedAt }
            )
        }

        fun fromNotes(notes: List<NoteRecord>): NotesPackage =
            NotesPackage(NotesPluginMetadata(), mergeNotesById(emptyList(), notes))
    }
}

internal fun mergeNotesById(
    existing: List<NoteRecord>,
    incoming: List<NoteRecord>
): List<NoteRecord> {
    val byId = LinkedHashMap<String, NoteRecord>()
    existing.forEach { byId[it.id] = it }
    incoming.forEach { byId[it.id] = it }
    return byId.values.sortedWith(compareByDescending<NoteRecord> { it.pinned }.thenByDescending { it.updatedAt })
}

internal fun searchNotes(notes: List<NoteRecord>, query: String): List<NoteRecord> {
    val term = query.trim()
    if (term.isBlank()) return emptyList()
    return notes.filter {
        it.title.contains(term, ignoreCase = true) ||
            it.text.contains(term, ignoreCase = true) ||
            it.tag.contains(term, ignoreCase = true)
    }
}

internal fun exactNotesByTitleOrTag(notes: List<NoteRecord>, value: String): List<NoteRecord> {
    val term = value.trim()
    if (term.isBlank()) return emptyList()
    val exactTitles = notes.filter { it.title.equals(term, ignoreCase = true) }
    return exactTitles.ifEmpty { notes.filter { it.tag.equals(term, ignoreCase = true) } }
}

/** Pure, JVM-testable part of attachment deletion; persistence and file I/O stay in NotesStore. */
internal fun detachNoteAttachment(note: NoteRecord, attachmentId: String): Pair<NoteRecord, NoteAttachment> {
    val removed = note.attachments.firstOrNull { it.id == attachmentId } ?: error("Вложение не найдено.")
    return note.copy(attachments = note.attachments.filterNot { it.id == attachmentId }) to removed
}
