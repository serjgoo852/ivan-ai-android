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
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import com.ivan.ai.R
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

        val title = TextView(context).apply {
            text = context.getString(R.string.image_viewer_zoom_hint)
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(0x99000000.toInt())
        }
        root.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(18)
        })

        val close = Button(context).apply {
            text = "×"
            textSize = 26f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(close, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(12)
            marginEnd = dp(12)
        })

        val save = Button(context).apply {
            text = context.getString(R.string.image_viewer_save)
            setOnClickListener {
                val result = saveToGallery(source)
                Toast.makeText(
                    context,
                    if (result) R.string.image_viewer_saved else R.string.image_viewer_save_failed,
                    Toast.LENGTH_LONG
                ).show()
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

    private fun saveToGallery(source: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "IvanAI-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Ivan AI")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val destination = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            val input = resolver.openInputStream(source) ?: throw IOException("Image source unavailable")
            val output = resolver.openOutputStream(destination) ?: throw IOException("Gallery destination unavailable")
            input.use { src -> output.use { dst -> src.copyTo(dst) } }
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(destination, ready, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(destination, null, null)
            false
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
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
