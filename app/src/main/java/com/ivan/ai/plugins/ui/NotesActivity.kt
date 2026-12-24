package com.ivan.ai.plugins.ui

import android.os.Bundle
import android.net.Uri
import android.util.Log
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore

/** Stable Activity entry point for both chat-card taps and reminder notification taps. */
class NotesActivity : AppCompatActivity() {
    private lateinit var store: NotesStore
    private var importCallback: ((NotesPackage) -> Unit)? = null
    private var restoreOverlayOnFinish = false
    private var pendingExport: String? = null

    private val importPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = importCallback
        importCallback = null
        if (uri == null || callback == null) return@registerForActivityResult
        runCatching {
            val input = try {
                contentResolver.openInputStream(uri)
            } catch (error: Exception) {
                throw IllegalArgumentException(
                    "Не удалось открыть выбранный JSON-файл. Проверьте доступ к файлу и повторите импорт.",
                    error
                )
            } ?: throw IllegalArgumentException(getString(R.string.ui_error_open_notes_json))
            input.use { stream -> NotesPackage.parse(stream) }
        }.onSuccess(callback).onFailure { error ->
            val detail = error.message
                ?.takeUnless { it.contains("Input length", ignoreCase = true) }
                ?: "Файл повреждён или сохранён не в UTF-8. Проверьте JSON и повторите импорт."
            Toast.makeText(this, getString(R.string.plugin_notes_import_failed, detail), Toast.LENGTH_LONG).show()
            Log.w("IvanAI.Notes", "NOTES_JSON_IMPORT_FAILED", error)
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

    // Both launchers belong to this Activity (never to the dialog window).
    // GetContent is the primary route on Huawei; OpenDocument is a SAF fallback.
    private var onAttachmentPicked: ((Uri?) -> Unit)? = null
    private val attachmentPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        deliverAttachmentResult(uri)
    }
    private val attachmentSafPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        deliverAttachmentResult(uri)
    }

    private fun deliverAttachmentResult(uri: Uri?) {
        val callback = onAttachmentPicked
        onAttachmentPicked = null
        callback?.invoke(uri)
    }

    private fun launchAttachmentPicker(imagesOnly: Boolean, callback: (Uri?) -> Unit) {
        onAttachmentPicked = callback
        val mimeType = if (imagesOnly) "image/*" else "*/*"
        runCatching {
            attachmentPicker.launch(mimeType)
        }.onFailure { getContentError ->
            Log.w("IvanAI.Notes", "GET_CONTENT_PICKER_FAILED; trying ACTION_OPEN_DOCUMENT", getContentError)
            runCatching {
                attachmentSafPicker.launch(arrayOf(mimeType))
            }.onFailure { safError ->
                onAttachmentPicked = null
                callback(null)
                Log.e("IvanAI.Notes", "NOTES_ATTACHMENT_PICKER_UNAVAILABLE", safError)
                Toast.makeText(
                    this,
                    "Не удалось открыть выбор файлов. Проверьте доступность приложения «Файлы» и повторите попытку.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = NotesStore(this)
        restoreOverlayOnFinish = intent.getBooleanExtra(EXTRA_RESTORE_OVERLAY, false)
        window.setBackgroundDrawableResource(R.color.surface_main)
        setContentView(FrameLayout(this).apply { setBackgroundColor(getColor(R.color.surface_main)) })
        val openNoteId = intent.getStringExtra(EXTRA_NOTE_ID)
        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) showNotesDialog(openNoteId)
        }, 140L)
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
            onPickAttachment = { imagesOnly, callback ->
                window.decorView.post { launchAttachmentPicker(imagesOnly, callback) }
            }
        ).show(openNoteId) { if (!isFinishing) finish() }
    }

    override fun onDestroy() {
        if (isFinishing && restoreOverlayOnFinish) {
            runCatching {
                startService(android.content.Intent(this, com.ivan.ai.service.OverlayForegroundService::class.java).apply {
                    action = com.ivan.ai.service.OverlayForegroundService.ACTION_RESTORE_OVERLAY_AFTER_NOTES
                })
            }.onFailure { android.util.Log.w("IvanAI.Notes", "OVERLAY_RESTORE_AFTER_NOTES_FAILED", it) }
        }
        super.onDestroy()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    companion object {
        const val EXTRA_NOTE_ID = "com.ivan.ai.notes.EXTRA_NOTE_ID"
        const val EXTRA_RESTORE_OVERLAY = "com.ivan.ai.notes.EXTRA_RESTORE_OVERLAY"
    }
}
