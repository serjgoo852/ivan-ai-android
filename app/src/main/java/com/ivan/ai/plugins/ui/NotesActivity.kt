package com.ivan.ai.plugins.ui

import android.os.Bundle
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
            val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.ui_error_open_notes_json))
            input.use { stream -> NotesPackage.parse(stream) }
        }.onSuccess(callback).onFailure {
            Toast.makeText(this, getString(R.string.plugin_notes_import_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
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

    // Keep new Notes picker registered after the original import/export launchers.
    private var onAttachmentPicked: ((android.net.Uri?) -> Unit)? = null
    private val attachmentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = onAttachmentPicked
        onAttachmentPicked = null
        callback?.invoke(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = NotesStore(this)
        restoreOverlayOnFinish = intent.getBooleanExtra(EXTRA_RESTORE_OVERLAY, false)
        window.setBackgroundDrawableResource(R.color.surface_main)
        setContentView(FrameLayout(this))
        showNotesDialog(intent.getStringExtra(EXTRA_NOTE_ID))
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
                onAttachmentPicked = callback
                runCatching {
                    attachmentPicker.launch(if (imagesOnly) arrayOf("image/*") else arrayOf("*/*"))
                }.onFailure {
                    onAttachmentPicked = null
                    callback(null)
                    Toast.makeText(this, it.localizedMessage ?: getString(R.string.ui_error_open_selected_file), Toast.LENGTH_LONG).show()
                }
            }
        ).show(openNoteId) { if (!isFinishing) finish() }
    }

    override fun onDestroy() {
        if (isFinishing && restoreOverlayOnFinish) {
            runCatching {
                startService(android.content.Intent(this, com.ivan.ai.service.OverlayForegroundService::class.java).apply {
                    action = com.ivan.ai.service.OverlayForegroundService.ACTION_RESTORE_HANDLE_AFTER_FULLSCREEN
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
