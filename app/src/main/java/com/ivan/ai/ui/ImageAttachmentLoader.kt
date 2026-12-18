package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Decodes selected images off the UI thread, applies EXIF orientation, and
 * produces bounded PNG bytes for LiteRT-LM's Content.ImageBytes input.
 */
internal object ImageAttachmentLoader {
    private const val MAX_DIMENSION = 1024
    private const val MAX_ENCODED_BYTES = 6 * 1024 * 1024

    fun loadPngBytes(context: Context, uri: Uri): ByteArray {
        val resolver = context.contentResolver
        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть изображение.")
        boundsStream.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Файл не является корректным изображением.")
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: throw IOException("Не удалось декодировать изображение.")

        var working = decoded
        try {
            val scale = minOf(
                MAX_DIMENSION.toFloat() / working.width,
                MAX_DIMENSION.toFloat() / working.height,
                1f
            )
            if (scale < 1f) {
                val resized = Bitmap.createScaledBitmap(
                    working,
                    (working.width * scale).toInt().coerceAtLeast(1),
                    (working.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (resized !== working) working.recycle()
                working = resized
            }

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            }
            if (!matrix.isIdentity) {
                val oriented = Bitmap.createBitmap(
                    working, 0, 0, working.width, working.height, matrix, true
                )
                if (oriented !== working) {
                    working.recycle()
                    working = oriented
                }
            }

            return ByteArrayOutputStream().use { output ->
                if (!working.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw IOException("Не удалось подготовить изображение для анализа.")
                }
                val bytes = output.toByteArray()
                if (bytes.size > MAX_ENCODED_BYTES) {
                    throw IOException("Изображение слишком большое после обработки.")
                }
                bytes
            }
        } finally {
            if (!working.isRecycled) working.recycle()
        }
    }

    private fun calculateSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        while (width / (sampleSize * 2) >= MAX_DIMENSION &&
            height / (sampleSize * 2) >= MAX_DIMENSION
        ) {
            sampleSize *= 2
        }
        return sampleSize
    }
}
