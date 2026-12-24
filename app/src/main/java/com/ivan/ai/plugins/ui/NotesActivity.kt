package com.ivan.ai.plugins.ui

import android.os.Bundle
import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.widget.FrameLayout
import android.widget.Toast
import android.util.Log
import android.content.Intent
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
import com.ivan.ai.ui.VoiceUiState

/** Stable Activity entry point for both chat-card taps and reminder notification taps. */
class NotesActivity : AppCompatActivity() {
    private lateinit var store: NotesStore
    private var importCallback: ((NotesPackage) -> Unit)? = null
    private var pendingExport: String? = null
    private var pendingDownload: NoteAttachment? = null
    private var pendingAttachmentNoteId: String? = null
    private var pendingAttachmentCallback: ((List<NoteAttachment>) -> Unit)? = null
    private var closeReceiverRegistered = false
    private var notesVoiceController: com.ivan.ai.ui.VoiceController? = null
    private var notesVoiceStateCallback: ((VoiceUiState) -> Unit)? = null
    private var pendingNotesVoiceStateCallback: ((VoiceUiState) -> Unit)? = null

    private val microphonePermission = registerForActivityResult(RequestPermission()) { granted ->
        val callback = pendingNotesVoiceStateCallback ?: {}
        pendingNotesVoiceStateCallback = null
        if (granted) toggleNotesVoice(callback)
        else {
            callback(VoiceUiState.IDLE)
            Toast.makeText(this, "Для голосового закрытия заметок нужно разрешение на микрофон.", Toast.LENGTH_LONG).show()
        }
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
            val displayName = contentResolver.query(
                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            val mimeType = contentResolver.getType(uri)
            val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.ui_error_open_notes_json))
            input.use { stream -> com.ivan.ai.plugins.notes.NotesPackageImportReader.parse(stream, mimeType, displayName) }
        }.onSuccess(callback).onFailure {
            Log.w("IvanAI.Notes", "NOTES_JSON_IMPORT_REJECTED: uri=$uri; reason=${it.message}", it)
            Toast.makeText(this, getString(R.string.plugin_notes_import_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    // Activity-owned launchers; retain multi-select and fall back for OEM document providers.
    private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importPickedAttachments(uris)
        else clearPendingAttachmentPick()
    }

    private val attachmentDocumentFallbackPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPickedAttachments(listOf(uri))
        else clearPendingAttachmentPick()
    }

    private val attachmentFallbackPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importPickedAttachments(listOf(uri))
        else {
            clearPendingAttachmentPick()
            Log.i("IvanAI.Notes", "ATTACHMENT_SAF_GET_CONTENT_CANCELLED")
        }
    }

    private fun clearPendingAttachmentPick() {
        pendingAttachmentNoteId = null
        pendingAttachmentCallback = null
    }

    private fun importPickedAttachments(uris: List<android.net.Uri>) {
        val noteId = pendingAttachmentNoteId
        val callback = pendingAttachmentCallback
        clearPendingAttachmentPick()
        if (callback == null) {
            showAttachmentPickerError("selected URI received without an active note editor")
            return
        }
        val failures = mutableListOf<String>()
        val temporaryAttachments = mutableListOf<NoteAttachment>()
        uris.forEach { uri ->
            var target: java.io.File? = null
            runCatching {
                val directory = java.io.File(filesDir, "notes_attachments").apply {
                    if (!exists() && !mkdirs()) error("Не удалось создать папку вложений: " + absolutePath)
                }.canonicalFile
                val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: "attachment"
                val safeDisplayName = displayName.substringAfterLast('/').take(180).ifBlank { "attachment" }
                val extension = safeDisplayName.substringAfterLast('.', "").takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) }
                val fileName = java.util.UUID.randomUUID().toString() + (extension?.let { "." + it } ?: ".bin")
                target = java.io.File(directory, fileName).canonicalFile
                require(target!!.parentFile == directory) { "Недопустимый путь файла вложения." }
                val input = contentResolver.openInputStream(uri) ?: error("Не удалось прочитать выбранный файл: " + safeDisplayName)
                input.use { source -> target!!.outputStream().use { source.copyTo(it) } }
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                val attachment = NoteAttachment(java.util.UUID.randomUUID().toString(), fileName, safeDisplayName, mime, target!!.length())
                if (noteId == null) temporaryAttachments += attachment else store.addAttachment(noteId, attachment)
                Log.i("IvanAI.Notes", "ATTACHMENT_IMPORTED: noteId=" + (noteId ?: "new-note-staging") + "; name=" + safeDisplayName + "; bytes=" + target!!.length())
            }.onFailure { error ->
                target?.delete()
                Log.e("IvanAI.Notes", "ATTACHMENT_IMPORT_FAILED: uri=" + uri + "; noteId=" + noteId, error)
                failures += (error.message ?: error.javaClass.simpleName)
            }
        }
        callback(if (noteId == null) temporaryAttachments else store.loadForUi().firstOrNull { it.id == noteId }?.attachments.orEmpty())
        if (failures.isNotEmpty()) {
            Toast.makeText(this, "Не удалось добавить " + failures.size + " вложений: " + failures.first(), Toast.LENGTH_LONG).show()
        }
    }

    private fun launchAttachmentPicker(noteId: String?, mimeTypes: Array<String>, callback: (List<NoteAttachment>) -> Unit) {
        if (isFinishing || isDestroyed || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            showAttachmentPickerError("NotesActivity is not a live STARTED Activity")
            return
        }
        pendingAttachmentNoteId = noteId
        pendingAttachmentCallback = callback
        window.decorView.post {
            if (isFinishing || isDestroyed ||
                !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                clearPendingAttachmentPick()
                showAttachmentPickerError("NotesActivity stopped before SAF picker launch")
                return@post
            }
            try {
                attachmentPicker.launch(mimeTypes)
                Log.i("IvanAI.Notes", "ATTACHMENT_SAF_LAUNCH: action=OPEN_MULTIPLE_DOCUMENTS; noteId=" + noteId)
            } catch (error: RuntimeException) {
                launchAttachmentDocumentFallback(noteId, mimeTypes, error)
            }
        }
    }

    private fun launchAttachmentDocumentFallback(noteId: String?, mimeTypes: Array<String>, primaryError: Throwable) {
        try {
            if (isFinishing || isDestroyed ||
                !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                error("NotesActivity is no longer RESUMED")
            }
            attachmentDocumentFallbackPicker.launch(mimeTypes)
            Log.w("IvanAI.Notes", "ATTACHMENT_SAF_OPEN_DOCUMENT_FALLBACK: noteId=" + noteId +
                "; primary=" + primaryError.javaClass.simpleName + ": " + primaryError.message, primaryError)
        } catch (fallbackError: Throwable) {
            launchAttachmentGetContentFallback(noteId, mimeTypes, primaryError, fallbackError)
        }
    }

    private fun launchAttachmentGetContentFallback(noteId: String?, mimeTypes: Array<String>, primaryError: Throwable, documentError: Throwable) {
        try {
            if (isFinishing || isDestroyed ||
                !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                error("NotesActivity is no longer RESUMED")
            }
            attachmentFallbackPicker.launch("*/*")
            Log.w("IvanAI.Notes", "ATTACHMENT_SAF_GET_CONTENT_FALLBACK: noteId=" + noteId +
                "; primary=" + primaryError.message + "; openDocument=" + documentError.message, documentError)
        } catch (fallbackError: Throwable) {
            clearPendingAttachmentPick()
            Log.e("IvanAI.Notes", "ATTACHMENT_PICKER_UNAVAILABLE: primary=" + primaryError.message +
                "; openDocument=" + documentError.message + "; getContent=" + fallbackError.message, fallbackError)
            showAttachmentPickerError("SAF OpenMultipleDocuments: " + (primaryError.message ?: primaryError.javaClass.simpleName) +
                "; OpenDocument: " + (documentError.message ?: documentError.javaClass.simpleName) +
                "; GetContent: " + (fallbackError.message ?: fallbackError.javaClass.simpleName))
        }
    }

    private fun showAttachmentPickerError(reason: String) {
        Log.e("IvanAI.Notes", "ATTACHMENT_PICKER_ERROR: " + reason)
        Toast.makeText(this, "Выбор файлов недоступен: " + reason, Toast.LENGTH_LONG).show()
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

    private fun toggleNotesVoice(onStateChanged: (VoiceUiState) -> Unit = {}) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingNotesVoiceStateCallback = onStateChanged
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        notesVoiceStateCallback = onStateChanged
        val controller = notesVoiceController ?: com.ivan.ai.ui.VoiceController(
            context = this,
            onRecognized = { phrase ->
                val normalized = NotesNavigationCommandParser.normalize(phrase)
                val command = NotesNavigationCommandParser.parseNormalized(normalized)
                Log.i(
                    "IvanAI.NotesVoice",
                    "NOTES_VOICE_MATCH_INPUT: rawChars=${phrase.length}; normalizedChars=${normalized.length}; " +
                        "raw=\"$phrase\"; normalized=\"$normalized\"; command=$command"
                )
                when (command) {
                    NotesNavigationCommand.CLOSE -> {
                        Log.i("IvanAI.NotesVoice", "NOTES_VOICE_COMMAND_EXECUTED: CLOSE")
                        NotesScreenController.close(this)
                    }
                    NotesNavigationCommand.OPEN -> {
                        Log.i("IvanAI.NotesVoice", "NOTES_VOICE_COMMAND_EXECUTED: OPEN_ALREADY_VISIBLE")
                        Toast.makeText(this, "Заметки уже открыты.", Toast.LENGTH_SHORT).show()
                    }
                    null -> {
                        Log.w("IvanAI.NotesVoice", "NOTES_VOICE_COMMAND_NOT_MATCHED: normalized=\"$normalized\"")
                        Toast.makeText(this, "Команда не распознана. Скажите «закрой заметки».", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onVoiceStateChanged = { state ->
                runOnUiThread { notesVoiceStateCallback?.invoke(state) }
                Log.i("IvanAI.NotesVoice", "NOTES_VOICE_STATE: $state")
            },
            onDiagnosticChanged = { diagnostic ->
                Log.i("IvanAI.NotesVoice", diagnostic)
                runOnUiThread {
                    if (diagnostic.contains("timeout", ignoreCase = true) || diagnostic.contains("failed", ignoreCase = true)) {
                        if (!isFinishing && !isDestroyed) {
                            AlertDialog.Builder(this)
                                .setTitle("Ошибка голосового распознавания")
                                .setMessage(diagnostic)
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            },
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
                importPicker.launch(arrayOf("application/json", "text/json", "application/octet-stream"))
            },
            { json ->
                pendingExport = json
                exportPicker.launch("ivan-notes.json")
            },
            onVoiceCommand = { onStateChanged -> toggleNotesVoice(onStateChanged) },
            onDownloadAttachment = { attachment ->
                pendingDownload = attachment
                attachmentDownloadPicker.launch(attachment.displayName.ifBlank { attachment.fileName })
            },
            onAddAttachments = { noteId, mimeTypes, callback ->
                launchAttachmentPicker(noteId, mimeTypes, callback)
            }
        ).show(openNoteId) { if (!isFinishing) NotesScreenController.close(this) }
    }

    override fun onDestroy() {
        if (closeReceiverRegistered) {
            runCatching { unregisterReceiver(closeNotesReceiver) }
            closeReceiverRegistered = false
        }
        notesVoiceStateCallback?.invoke(VoiceUiState.IDLE)
        notesVoiceStateCallback = null
        pendingNotesVoiceStateCallback = null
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
