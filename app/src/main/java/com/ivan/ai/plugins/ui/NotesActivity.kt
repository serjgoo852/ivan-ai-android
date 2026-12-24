package com.ivan.ai.plugins.ui

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NoteAttachment
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.notes.NotesNavigationCommand
import com.ivan.ai.plugins.notes.NotesNavigationCommandParser
import java.io.ByteArrayOutputStream

/** Stable Activity entry point for both chat-card taps and reminder notification taps. */
class NotesActivity : AppCompatActivity() {
    private lateinit var store: NotesStore
    private var importCallback: ((NotesPackage) -> Unit)? = null
    private var pendingExport: String? = null
    private var pendingDownload: NoteAttachment? = null
    private var closeReceiverRegistered = false
    private var notesVoiceController: com.ivan.ai.ui.VoiceController? = null

    private val microphonePermission = registerForActivityResult(RequestPermission()) { granted ->
        if (granted) toggleNotesVoice()
        else Toast.makeText(this, "Для голосового закрытия заметок нужно разрешение на микрофон.", Toast.LENGTH_LONG).show()
    }

    private val closeNotesReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action == NotesScreenController.ACTION_CLOSE_SCREEN && !isFinishing) finish()
        }
    }

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = importCallback
        importCallback = null
        if (uri == null || callback == null) return@registerForActivityResult
        runCatching {
            val output = ByteArrayOutputStream()
            val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.ui_error_open_notes_json))
            input.use { stream ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= NotesPackage.MAX_PACKAGE_BYTES) { getString(R.string.ui_error_notes_json_too_large) }
                    output.write(buffer, 0, count)
                }
            }
            NotesPackage.parse(output.toString(Charsets.UTF_8.name()))
        }.onSuccess(callback).onFailure {
            Toast.makeText(this, getString(R.string.plugin_notes_import_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private val attachmentDownloadPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val attachment = pendingDownload
        pendingDownload = null
        if (uri == null || attachment == null) return@registerForActivityResult
        runCatching {
            val directory = java.io.File(filesDir, "notes_attachments").canonicalFile
            val file = java.io.File(directory, attachment.fileName).canonicalFile
            require(file.parentFile == directory && file.isFile) { "Файл вложения не найден." }
            val output = contentResolver.openOutputStream(uri) ?: error("Не удалось создать файл в выбранной папке.")
            file.inputStream().use { input -> output.use { input.copyTo(it) } }
        }.onSuccess {
            Toast.makeText(this, getString(com.ivan.ai.R.string.plugin_notes_export_saved), Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, it.message ?: "Не удалось скачать вложение.", Toast.LENGTH_LONG).show()
        }
    }

    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = pendingExport
        pendingExport = null
        if (uri == null || json == null) return@registerForActivityResult
        runCatching {
            val output = contentResolver.openOutputStream(uri) ?: error(getString(R.string.ui_error_create_notes_json))
            output.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        }.onSuccess {
            Toast.makeText(this, R.string.plugin_notes_export_saved, Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, R.string.plugin_notes_export_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotesScreenController.hideOverlay(this)
        ContextCompat.registerReceiver(
            this,
            closeNotesReceiver,
            IntentFilter(NotesScreenController.ACTION_CLOSE_SCREEN),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        closeReceiverRegistered = true
        store = NotesStore(this)
        window.setBackgroundDrawableResource(R.color.surface_main)
        setContentView(FrameLayout(this))
        // Let the overlay service process the hide broadcast before the dialog window attaches.
        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) showNotesDialog(intent.getStringExtra(EXTRA_NOTE_ID))
        }, 120L)
    }

    private fun toggleNotesVoice() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val controller = notesVoiceController ?: com.ivan.ai.ui.VoiceController(
            context = this,
            onRecognized = { phrase ->
                when (NotesNavigationCommandParser.parse(phrase)) {
                    NotesNavigationCommand.CLOSE -> finish()
                    NotesNavigationCommand.OPEN -> Toast.makeText(this, "Заметки уже открыты.", Toast.LENGTH_SHORT).show()
                    null -> Toast.makeText(this, "Команда не распознана. Скажите «закрой заметки».", Toast.LENGTH_LONG).show()
                }
            },
            onVoiceStateChanged = { },
            onDiagnosticChanged = { },
            onSpeechStateChanged = { }
        ).also { notesVoiceController = it }
        controller.toggleListening()
    }

    private fun showNotesDialog(openNoteId: String?) {
        NotesDialog(
            this,
            store,
            { callback ->
                importCallback = callback
                importPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream", "*/*"))
            },
            { json ->
                pendingExport = json
                exportPicker.launch("ivan-notes.json")
            },
            onVoiceCommand = ::toggleNotesVoice,
            onDownloadAttachment = { attachment ->
                pendingDownload = attachment
                attachmentDownloadPicker.launch(attachment.displayName.ifBlank { attachment.fileName })
            }
        ).show(openNoteId) { if (!isFinishing) finish() }
    }

    override fun onDestroy() {
        if (closeReceiverRegistered) {
            runCatching { unregisterReceiver(closeNotesReceiver) }
            closeReceiverRegistered = false
        }
        notesVoiceController?.destroy()
        notesVoiceController = null
        NotesScreenController.restoreOverlay(this)
        super.onDestroy()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    companion object {
        const val EXTRA_NOTE_ID = "com.ivan.ai.notes.EXTRA_NOTE_ID"
    }
}
