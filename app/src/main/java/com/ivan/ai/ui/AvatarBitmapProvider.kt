package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Asynchronously decodes the single approved left portrait.
 *
 * No atlas cells or per-pixel transformations are prepared: those cells are
 * complete poses and cannot safely be composited as independent body layers.
 */
internal object AvatarBitmapProvider {
    private const val ASSET_NAME = "f057f76e-3300-4d03-8aeb-c550385ad345.png"

    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ivan-avatar-assets").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var cachedPortrait: Bitmap? = null
    private var isLoading = false
    private val pendingCallbacks = mutableListOf<(Bitmap?) -> Unit>()

    fun requestPortrait(context: Context, callback: (Bitmap?) -> Unit) {
        cachedPortrait?.let { bitmap ->
            mainHandler.post { callback(bitmap) }
            return
        }

        synchronized(lock) {
            cachedPortrait?.let { bitmap ->
                mainHandler.post { callback(bitmap) }
                return
            }
            pendingCallbacks += callback
            if (isLoading) return
            isLoading = true
        }

        val appContext = context.applicationContext
        worker.execute {
            val decoded = runCatching {
                appContext.assets.open(ASSET_NAME).use { stream ->
                    val source = BitmapFactory.decodeStream(stream)
                        ?: return@use null
                    try {
                        // Approved left portrait only; the right atlas is not used.
                        val left = (source.width * 14f / 1536f).toInt()
                            .coerceIn(0, source.width - 1)
                        val right = (source.width * 498f / 1536f).toInt()
                            .coerceIn(left + 1, source.width)
                        val top = (source.height * 63f / 1024f).toInt()
                            .coerceIn(0, source.height - 1)
                        val bottom = (source.height * 864f / 1024f).toInt()
                            .coerceIn(top + 1, source.height)
                        Bitmap.createBitmap(source, left, top, right - left, bottom - top)
                            .copy(Bitmap.Config.ARGB_8888, false)
                    } finally {
                        source.recycle()
                    }
                }
            }.getOrNull()

            val callbacks = synchronized(lock) {
                cachedPortrait = decoded
                isLoading = false
                pendingCallbacks.toList().also { pendingCallbacks.clear() }
            }
            mainHandler.post {
                callbacks.forEach { callback -> callback(decoded) }
            }
        }
    }
}
