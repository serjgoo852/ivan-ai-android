package com.ivan.ai.plugins.ui

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ivan.ai.plugins.notes.*
import com.ivan.ai.ui.VoiceController
import com.ivan.ai.ui.VoiceUiState
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class NotesActivity : AppCompatActivity() {
    private lateinit var store: NotesStore
    private lateinit var list: LinearLayout
    private var voice: VoiceController? = null
    private var voiceButton: Button? = null
    private var editor: EditText? = null
    private var selectedReminderAt: Long? = null
    private var reminderSelectionCallback: ((Long) -> Unit)? = null
    private var registered = false
    private var pendingExport: Attachment? = null
    private var picked: ((List<android.net.Uri>) -> Unit)? = null
    private data class Attachment(val dir: File, val file: File, val name: String, val mime: String)
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NotesScreenController.ACTION_CLOSE_SCREEN) finish()
        }
    }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = picked
        picked = null
        if (uri != null) callback?.invoke(listOf(uri))
    }
    private val fallbackPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = picked
        picked = null
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null) callback?.invoke(listOf(uri))
    }
    private fun pickAttachment() {
        check(!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            "Экран заметок не активен"
        }
        try {
            picker.launch(arrayOf("*/*"))
        } catch (first: Exception) {
            android.util.Log.w("IvanAI.Notes", "NOTES_OPEN_DOCUMENT_FAILED", first)
            try {
                fallbackPicker.launch(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))
            } catch (second: Exception) {
                picked = null
                android.util.Log.e("IvanAI.Notes", "NOTES_PICKER_FAILED", second)
                message("Не удалось открыть выбор файла: ${second.message ?: second.javaClass.simpleName}")
            }
        }
    }
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val item = pendingExport
        pendingExport = null
        if (uri != null && item != null) runCatching {
            val out = contentResolver.openOutputStream(uri) ?: error("Не удалось открыть файл")
            out.use { output -> item.file.inputStream().use { it.copyTo(output) } }
        }.onFailure { message(it.message ?: "Ошибка сохранения") }
    }
    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) toggleVoice() else message("Нет разрешения на микрофон")
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            showReminderPicker()
        } else {
            reminderSelectionCallback = null
            showNotificationSettingsDialog()
        }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun surface(color: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun message(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.navy_900))
        background = surface(
            ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.surface_panel),
            12
        ).apply {
            setStroke(dp(1), ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.blue_200))
        }
        setOnClickListener { runCatching(action).onFailure { message(it.message ?: "Ошибка") } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = NotesStore(applicationContext)
        val root = column().apply {
            setBackgroundColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.surface_main))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = "Заметки"; textSize = 22f; setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.navy_900)); typeface = android.graphics.Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(button("×") { finish() }.apply { contentDescription = "Закрыть заметки" })
        root.addView(header)
        root.addView(button("Новая заметка") { edit(null) })
        voiceButton = button("Голос") { toggleVoice() }.also { root.addView(it) }
        list = column()
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }
    override fun onStart() {
        super.onStart()
        if (!registered) {
            ContextCompat.registerReceiver(this, closeReceiver, IntentFilter(NotesScreenController.ACTION_CLOSE_SCREEN), ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        render()
    }
    override fun onStop() {
        if (registered) { unregisterReceiver(closeReceiver); registered = false }
        super.onStop()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); render() }
    override fun onDestroy() { voice?.destroy(); voice = null; super.onDestroy() }
    private fun toggleVoice() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            mic.launch(Manifest.permission.RECORD_AUDIO); return
        }
        val controller = voice ?: VoiceController(
            context = this,
            onRecognized = { phrase -> runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    when (val command = NotesChatIntentParser.parse(phrase)) {
                        NotesChatIntent.Close -> finish()
                        NotesChatIntent.Open -> message("Заметки уже открыты")
                        NotesChatIntent.Enable -> {
                            com.ivan.ai.plugins.core.PluginPreferences(this).setEnabled(NotesPackage.PLUGIN_ID, true)
                            message("Заметки включены")
                        }
                        NotesChatIntent.Disable -> {
                            com.ivan.ai.plugins.core.PluginPreferences(this).setEnabled(NotesPackage.PLUGIN_ID, false)
                            message("Заметки выключены")
                            finish()
                        }
                        is NotesChatIntent.Save -> appendOrSaveVoiceText(command.text)
                        is NotesChatIntent.Search -> showVoiceResults("Результаты поиска", store.search(command.query).map { it.text })
                        is NotesChatIntent.Delete -> {
                            when (val result = store.delete(command.target)) {
                                is NoteDeleteResult.Deleted -> {
                                    folder(result.note.id).deleteRecursively()
                                    render()
                                    message("Заметка удалена: ${result.note.title}")
                                }
                                is NoteDeleteResult.Ambiguous -> showVoiceResults("Уточните название заметки", result.matches.take(10).map { it.title })
                                NoteDeleteResult.NotFound -> message("Заметка не найдена")
                            }
                        }
                        NotesChatIntent.ListAll -> showVoiceResults("Все заметки", store.all().map { it.text })
                        else -> appendOrSaveVoiceText(phrase)
                    }
                }
            } },
            onVoiceStateChanged = { state -> runOnUiThread {
                voiceButton?.text = if (state == VoiceUiState.IDLE) "Голос" else "Остановить голос"
            } },
            onDiagnosticChanged = { diagnostic -> android.util.Log.i("IvanAI.NotesVoice", diagnostic) },
            onSpeechStateChanged = {}
        ).also { voice = it }
        controller.toggleListening()
    }
    private fun appendOrSaveVoiceText(text: String) {
        val value = text.trim()
        if (value.isBlank()) return
        val field = editor
        if (field != null) {
            field.append((if (field.text.isNotBlank()) " " else "") + value)
            return
        }
        runCatching {
            val parsed = NotesReminderTextParser.parse(value)
            val saved = store.save(parsed.text)
            parsed.reminderAt?.let { store.setReminder(saved.id, it) }
            render()
            message("Заметка сохранена: ${saved.text}")
        }.onFailure {
            android.util.Log.e("IvanAI.NotesVoice", "VOICE_NOTE_SAVE_FAILED", it)
            message("Не удалось сохранить заметку: ${it.message}")
        }
    }

    private fun showVoiceResults(title: String, values: List<String>) {
        val content = values.take(30).joinToString("\n\n").ifBlank { "Ничего не найдено." }
        AlertDialog.Builder(this).setTitle(title).setMessage(content)
            .setPositiveButton("Закрыть", null).show()
    }

    private fun folder(id: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        return File(File(filesDir, "notes_attachments"), hash)
    }
    private fun attachments(id: String): List<Attachment> = folder(id).listFiles().orEmpty().mapNotNull { dir ->
        runCatching {
            val meta = JSONObject(File(dir, "meta.json").readText())
            val file = File(dir, "data")
            if (!file.isFile) null else Attachment(dir, file, meta.getString("name"), meta.optString("mime", "application/octet-stream"))
        }.getOrNull()
    }
    private fun importAttachment(id: String, uri: android.net.Uri) {
        val existing = attachments(id)
        require(existing.size < 32) { "Не более 32 вложений" }
        val maxFileBytes = 20L * 1024L * 1024L
        val maxNoteBytes = 50L * 1024L * 1024L
        val existingBytes = existing.sumOf { it.file.length() }
        require(existingBytes < maxNoteBytes) { "Общий размер вложений заметки не должен превышать 50 МБ" }

        var name = "Файл"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = (it.getString(0) ?: name).take(160)
        }
        val dir = File(folder(id), UUID.randomUUID().toString())
        check(dir.mkdirs()) { "Не удалось создать папку" }
        try {
            val file = File(dir, "data")
            contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().buffered().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxFileBytes) { "Один файл не должен превышать 20 МБ" }
                        require(existingBytes + total <= maxNoteBytes) { "Общий размер вложений заметки не должен превышать 50 МБ" }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: error("Не удалось прочитать файл")
            File(dir, "meta.json").writeText(JSONObject().put("name", name)
                .put("mime", contentResolver.getType(uri) ?: "application/octet-stream").toString())
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }
    private fun open(item: Attachment) {
        if (item.mime.startsWith("image/")) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(item.file.path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
            val bitmap = BitmapFactory.decodeFile(item.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("Не удалось открыть изображение")
            val image = ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
            AlertDialog.Builder(this).setTitle(item.name).setView(image).setPositiveButton("Закрыть", null).show()
        } else {
            val uri = FileProvider.getUriForFile(this, packageName + ".notes.files", item.file)
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val notes = store.all()
        if (notes.isEmpty()) list.addView(TextView(this).apply { text = "Заметок пока нет."; textSize = 16f; setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.text_secondary)); setPadding(dp(12), dp(16), dp(12), dp(16)) })
        notes.forEach { note ->
            val card = column().apply { setPadding(dp(12), dp(10), dp(12), dp(10)); background = surface(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.surface_panel), 14).apply { setStroke(dp(1), ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.blue_200)) } }
            val title = note.title.trim()
            val body = note.text
            card.addView(TextView(this).apply {
                text = if (title.isBlank() || body.trimStart().startsWith(title, true)) body else "$title\n$body"
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.text_primary))
            })
            note.reminderAt?.let { at ->
                card.addView(TextView(this).apply {
                    text = "Напоминание: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(at))
                    setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.emerald_500))
                })
            }
            attachments(note.id).forEach { item ->
                card.addView(TextView(this).apply { text = "📎 " + item.name; setTextColor(ContextCompat.getColor(this@NotesActivity, com.ivan.ai.R.color.text_secondary)) })
                val row = LinearLayout(this@NotesActivity)
                row.addView(button("Открыть") { open(item) })
                row.addView(button("Скачать") { pendingExport = item; export.launch(item.name) })
                row.addView(button("Удалить") {
                    AlertDialog.Builder(this@NotesActivity).setMessage("Удалить вложение?")
                        .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ -> item.dir.deleteRecursively(); render() }.show()
                })
                card.addView(row)
            }
            card.addView(button("Редактировать / вложения") { edit(note) })
            card.addView(button("Удалить заметку") {
                AlertDialog.Builder(this).setMessage("Удалить заметку и её вложения?")
                    .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ ->
                        if (store.delete(note.id) is NoteDeleteResult.Deleted) folder(note.id).deleteRecursively()
                        render()
                    }.show()
            })
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }
    private fun requestNotificationPermissionThenPick(onSelected: (Long) -> Unit) {
        reminderSelectionCallback = onSelected
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            reminderSelectionCallback = null
            showNotificationSettingsDialog()
            return
        }
        showReminderPicker()
    }

    private fun showNotificationSettingsDialog() {
        AlertDialog.Builder(this)
            .setMessage("Чтобы Иван показывал напоминания, разрешите уведомления для приложения.")
            .setNegativeButton("Позже", null)
            .setPositiveButton("Настройки") { _, _ ->
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    )
                }.onFailure {
                    android.util.Log.e("IvanAI.Notes", "NOTIFICATION_SETTINGS_OPEN_FAILED", it)
                    message("Не удалось открыть настройки уведомлений")
                }
            }
            .show()
    }

    private fun showReminderPicker() {
        val cal = java.util.Calendar.getInstance().apply {
            selectedReminderAt?.let { timeInMillis = it }
        }
        android.app.DatePickerDialog(this, { _, year, month, day ->
            android.app.TimePickerDialog(this, { _, hour, minute ->
                cal.set(year, month, day, hour, minute, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                if (cal.timeInMillis > System.currentTimeMillis()) {
                    selectedReminderAt = cal.timeInMillis
                    reminderSelectionCallback?.invoke(cal.timeInMillis)
                    reminderSelectionCallback = null
                } else {
                    message("Выберите время в будущем")
                }
            }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), true).show()
        }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
    }

    private fun edit(note: NoteRecord?) {
        val body = column().apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val field = EditText(this).apply {
            hint = "Текст заметки"; setText(note?.text.orEmpty()); minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        editor = field
        body.addView(field)
        var reminderAt: Long? = note?.reminderAt
        selectedReminderAt = reminderAt
        var savedId: String? = note?.id
        val staged = mutableListOf<android.net.Uri>()
        val label = TextView(this)
        body.addView(button("Добавить фото или документ") {
            picked = { uris -> staged.addAll(uris); label.text = "Выбрано файлов: ${staged.size}" }
            pickAttachment()
        })
        body.addView(label)
        val reminderLabel = TextView(this)
        fun showReminder() {
            reminderAt = selectedReminderAt
            reminderLabel.text = reminderAt?.let { "Напоминание: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "Напоминание не установлено"
        }
        showReminder()
        body.addView(reminderLabel)
        body.addView(button("Установить напоминание") {
            requestNotificationPermissionThenPick { selected ->
                reminderAt = selected
                selectedReminderAt = selected
                showReminder()
            }
        })
        body.addView(button("Убрать напоминание") { reminderAt = null; selectedReminderAt = null; showReminder() })
        body.addView(button("Голосовой ввод") { toggleVoice() })
        val dialog = AlertDialog.Builder(this).setTitle(if (note == null) "Новая заметка" else "Редактировать")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val text = field.text.toString().trim()
                    require(text.isNotBlank()) { "Введите текст заметки" }
                    val parsed = NotesReminderTextParser.parse(text)
                    val saved = savedId?.let { store.updateText(it, parsed.text) } ?: store.save(parsed.text)
                    savedId = saved.id
                    val due = parsed.reminderAt ?: selectedReminderAt ?: reminderAt
                    if (due != note?.reminderAt) store.setReminder(saved.id, due)
                    while (staged.isNotEmpty()) {
                        importAttachment(saved.id, staged.first())
                        staged.removeAt(0)
                    }
                }.onSuccess { dialog.dismiss(); render() }
                 .onFailure { message(it.message ?: "Ошибка сохранения"); render() }
            }
        }
        dialog.setOnDismissListener { editor = null; selectedReminderAt = null; reminderSelectionCallback = null; voice?.destroy(); voice = null; voiceButton?.text = "Голос" }
        dialog.show()
    }
}
