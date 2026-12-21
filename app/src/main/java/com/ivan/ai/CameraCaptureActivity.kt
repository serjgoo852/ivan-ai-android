package com.ivan.ai

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat

class CameraCaptureActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var statusView: TextView
    private lateinit var captureButton: Button
    private lateinit var switchButton: Button
    private var imageCapture: ImageCapture? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var captureInProgress = false

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera() else {
            statusView.text = getString(R.string.camera_permission_denied)
            captureButton.isEnabled = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera_capture)
        previewView = findViewById(R.id.cameraPreview)
        statusView = findViewById(R.id.cameraStatus)
        captureButton = findViewById(R.id.cameraCaptureButton)
        switchButton = findViewById(R.id.cameraSwitchButton)
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

        findViewById<View>(R.id.cameraCloseButton).setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }
        switchButton.setOnClickListener {
            cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else CameraSelector.DEFAULT_BACK_CAMERA
            startCamera()
        }
        captureButton.setOnClickListener { captureFrame() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) startCamera() else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        statusView.text = getString(R.string.camera_screen_title)
        captureButton.isEnabled = false
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                if (!provider.hasCamera(cameraSelector)) {
                    statusView.text = getString(R.string.camera_unavailable)
                    return@addListener
                }
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                Log.w("IvanAI.Camera", "bindToLifecycle start; selector=$cameraSelector")
                provider.bindToLifecycle(this, cameraSelector, preview, capture)
                Log.i("IvanAI.Camera", "bindToLifecycle success; selector=$cameraSelector")
                imageCapture = capture
                statusView.text = getString(R.string.camera_preview_ready)
                captureButton.isEnabled = true
            } catch (exception: Exception) {
                Log.e("IvanAI.Camera", "bindToLifecycle failed", exception)
                imageCapture = null
                statusView.text = getString(R.string.camera_unavailable)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun captureFrame() {
        val capture = imageCapture ?: return
        if (captureInProgress) return
        captureInProgress = true
        captureButton.isEnabled = false
        statusView.text = getString(R.string.camera_capture_saving)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ivan_camera_" + System.currentTimeMillis() + ".jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Ivan AI")
        }
        val output = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        capture.takePicture(output, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    captureInProgress = false
                    val uri = results.savedUri
                    if (uri == null) {
                        statusView.text = getString(R.string.camera_capture_failed)
                        captureButton.isEnabled = true
                        return
                    }
                    setResult(RESULT_OK, Intent().setData(uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    finish()
                }
                override fun onError(exception: ImageCaptureException) {
                    Log.e("IvanAI.Camera", "OnImageSavedCallback.onError: ${exception.message}", exception)
                    captureInProgress = false
                    statusView.text = getString(R.string.camera_capture_failed)
                    captureButton.isEnabled = true
                }
            })
    }
}
