package com.ivan.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ivan.ai.attachment.AttachmentContentExtractor
import com.ivan.ai.databinding.ActivityMainBinding
import com.ivan.ai.service.OverlayForegroundService
import com.ivan.ai.service.OverlayImportContract
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = false)
    }
    private val activationPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = true)
    }

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                binding.overlayStatus.text = getString(R.string.microphone_permission_denied)
            }
            startOverlayService()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        handlePickerRequest(intent)

        binding.btnStartOverlay.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    startOverlayService()
                }
            } else {
                val permissionIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(permissionIntent)
            }
        }

        binding.btnStopOverlay.setOnClickListener {
            stopService(Intent(this, OverlayForegroundService::class.java))
        }

        binding.btnModel.setOnClickListener {
            startActivity(Intent(this, ModelActivity::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePickerRequest(intent)
    }

    private fun handlePickerRequest(intent: Intent?) {
        when (intent?.action) {
            OverlayImportContract.ACTION_PICK_DOCUMENT -> documentPicker.launch(arrayOf("*/*"))
            OverlayImportContract.ACTION_PICK_ACTIVATION -> activationPicker.launch(arrayOf("*/*"))
        }
    }

    private fun forwardImportedUri(uri: Uri?, isActivation: Boolean) {
        if (uri == null) return
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        if (isActivation) {
            dispatchImportedUri(uri, isActivation = true)
            return
        }

        val displayName = queryDisplayName(uri)
        val mimeType = contentResolver.getType(uri).orEmpty()
        if (!AttachmentContentExtractor.requiresPreprocessing(displayName, mimeType)) {
            dispatchImportedUri(uri, isActivation = false)
            return
        }

        Toast.makeText(this, R.string.attachment_analysis_started, Toast.LENGTH_LONG).show()
        attachmentExecutor.execute {
            val result = AttachmentContentExtractor.extract(
                applicationContext,
                uri,
                displayName,
                mimeType
            )
            mainHandler.post {
                dispatchImportedUri(
                    uri = uri,
                    isActivation = false,
                    analysisContext = result.context,
                    analysisError = result.error
                )
            }
        }
    }

    private fun dispatchImportedUri(
        uri: Uri,
        isActivation: Boolean,
        analysisContext: String? = null,
        analysisError: String? = null
    ) {
        val importIntent = Intent(applicationContext, OverlayForegroundService::class.java).apply {
            action = OverlayImportContract.ACTION_IMPORT_URI
            data = uri
            putExtra(OverlayImportContract.EXTRA_IS_ACTIVATION, isActivation)
            putExtra(OverlayImportContract.EXTRA_ANALYSIS_CONTEXT, analysisContext)
            putExtra(OverlayImportContract.EXTRA_ANALYSIS_ERROR, analysisError)
        }
        runCatching {
            ContextCompat.startForegroundService(applicationContext, importIntent)
        }.onFailure {
            Toast.makeText(
                applicationContext,
                getString(R.string.document_read_error, queryDisplayName(uri), it.message ?: "ошибка запуска"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun queryDisplayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: "файл")

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            binding.overlayStatus.text = if (Settings.canDrawOverlays(this)) {
                getString(R.string.overlay_permission_granted)
            } else {
                getString(R.string.overlay_permission_required)
            }
        }
    }

    private fun startOverlayService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayForegroundService::class.java)
        )
    }

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val attachmentExecutor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "Ivan-Attachment-Analysis").apply {
                priority = Thread.NORM_PRIORITY - 1
            }
        }
    }
}
