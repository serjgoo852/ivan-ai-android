package com.ivan.ai.ui

import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.LinearLayout
import android.text.TextUtils
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import com.ivan.ai.R
import java.io.File
import java.io.FileNotFoundException
import java.io.FileInputStream
import java.io.InputStream
import java.io.IOException

/** Full-screen overlay image viewer with pinch zoom, pan and gallery export. */
internal class ImageViewerDialog(private val context: Context) {
    fun show(rawUri: String) {
        val source = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return
        val dialog = Dialog(context)
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val image = ZoomableChatImageView(context).apply {
            setImageURI(source)
            contentDescription = context.getString(R.string.image_viewer_title)
            setBackgroundColor(Color.BLACK)
        }
        root.addView(image, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.image_viewer_zoom_hint)
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0x99000000.toInt())
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginEnd = dp(8)
        })

        val close = Button(context).apply {
            text = "×"
            contentDescription = context.getString(R.string.image_viewer_close)
            textSize = 26f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            topMargin = dp(12)
            leftMargin = dp(12)
            rightMargin = dp(12)
        })

        val save = Button(context).apply {
            text = context.getString(R.string.image_viewer_save)
            setOnClickListener {
                isEnabled = false
                text = context.getString(R.string.image_viewer_saving)
                Thread({
                    val failure = try {
                        saveToGallery(source)
                        null
                    } catch (error: Exception) {
                        error
                    }
                    post {
                        isEnabled = true
                        text = context.getString(R.string.image_viewer_save)
                        if (failure == null) {
                            Toast.makeText(context, R.string.image_viewer_saved, Toast.LENGTH_LONG).show()
                        } else {
                            val reason = when (failure) {
                                is SecurityException -> "SecurityException"
                                is java.io.FileNotFoundException -> "FileNotFoundException"
                                is IOException -> "IOException"
                                else -> failure.javaClass.simpleName
                            }
                            val detail = failure.localizedMessage?.take(180)
                                ?: context.getString(R.string.image_viewer_save_error_unknown)
                            android.util.Log.e("IvanAI.Gallery", "SAVE_FAILED: uri=$source; reason=$reason; detail=$detail", failure)
                            Toast.makeText(
                                context,
                                context.getString(R.string.image_viewer_save_error_reason, reason, detail),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }, "ivan-gallery-save").apply {
                    isDaemon = true
                    start()
                }
            }
        }
        root.addView(save, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(24)
        })

        dialog.setContentView(root)
        dialog.setOnDismissListener { image.setImageDrawable(null) }
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.black)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.18f }
        }
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    }

    private fun saveToGallery(source: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw IOException("MediaStore RELATIVE_PATH requires Android 10 or newer.")
        }
        val resolver = context.contentResolver
        var destination: Uri? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "IvanAI-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/IvanAI")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val destinationUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore insert returned null.")
            destination = destinationUri

            val copiedBytes = openImageSource(context, source).use { input ->
                val output = resolver.openOutputStream(destinationUri, "w")
                    ?: throw IOException("MediaStore output stream is unavailable.")
                output.use { stream ->
                    val count = input.copyTo(stream, 64 * 1024)
                    stream.flush()
                    count
                }
            }
            if (copiedBytes <= 0L) throw IOException("The source image is empty.")

            val published = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            val updatedRows = resolver.update(destinationUri, published, null, null)
            if (updatedRows != 1) {
                throw IOException("MediaStore did not publish the image (updated rows: $updatedRows).")
            }
        } catch (error: Exception) {
            destination?.let { uri ->
                runCatching { resolver.delete(uri, null, null) }
                    .onFailure { cleanupError ->
                        android.util.Log.e("IvanAI.Gallery", "Could not remove incomplete MediaStore row: $uri", cleanupError)
                    }
            }
            throw error
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}

/** Opens the actual backing store for the image URI used by chat history. */
internal fun openImageSource(context: Context, source: Uri): InputStream = when (source.scheme?.lowercase()) {
    // DiagramPngFileStore returns File objects under filesDir/ivan_diagram_images; its URI is file://.
    "file" -> FileInputStream(File(source.path ?: throw FileNotFoundException("File URI has no path.")))
    // Imported photos and other SAF attachments arrive as content:// URIs.
    "content" -> context.contentResolver.openInputStream(source)
        ?: throw FileNotFoundException("Content provider returned no input stream for $source.")
    else -> throw IOException("Unsupported image URI scheme: ${source.scheme ?: "(none)"}.")
}

private class ZoomableChatImageView(context: Context) : AppCompatImageView(context) {
    private val imageMatrixValues = Matrix()
    private val values = FloatArray(9)
    private var currentScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val next = (currentScale * detector.scaleFactor).coerceIn(1f, 6f)
            val factor = next / currentScale
            imageMatrixValues.postScale(factor, factor, detector.focusX, detector.focusY)
            currentScale = next
            imageMatrix = imageMatrixValues
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImage()
    }

    override fun setImageURI(uri: Uri?) {
        super.setImageURI(uri)
        post { fitImage() }
    }

    private fun fitImage() {
        val drawable = drawable ?: return
        if (width <= 0 || height <= 0 || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) return
        val scale = minOf(width.toFloat() / drawable.intrinsicWidth, height.toFloat() / drawable.intrinsicHeight)
        val dx = (width - drawable.intrinsicWidth * scale) / 2f
        val dy = (height - drawable.intrinsicHeight * scale) / 2f
        imageMatrixValues.reset()
        imageMatrixValues.setScale(scale, scale)
        imageMatrixValues.postTranslate(dx, dy)
        currentScale = 1f
        imageMatrix = imageMatrixValues
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> if (!scaleDetector.isInProgress && currentScale > 1f) {
                val dx = event.x - lastX
                val dy = event.y - lastY
                imageMatrixValues.postTranslate(dx, dy)
                imageMatrix = imageMatrixValues
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
