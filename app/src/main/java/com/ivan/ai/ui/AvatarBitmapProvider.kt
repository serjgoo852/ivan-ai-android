package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Decodes the approved portrait and its optional, pixel-aligned facial overlays.
 *
 * Every source image is a full 1536x1024 canvas. The same crop is applied to
 * the portrait and all masks so that their pixels remain registered.
 */
internal object AvatarBitmapProvider {
    private const val PORTRAIT_NAME = "f057f76e-3300-4d03-8aeb-c550385ad345.png"
    private const val MASK_DIRECTORY = "avatar_face_masks"
    private const val SOURCE_WIDTH = 1536
    private const val SOURCE_HEIGHT = 1024
    private const val CROP_LEFT = 14
    private const val CROP_TOP = 63
    private const val CROP_RIGHT = 498
    private const val CROP_BOTTOM = 864

    private val maskNames = linkedMapOf(
        AvatarLayerRenderer.FaceLayer.FACE_RESTORE to "face_restore.png",
        AvatarLayerRenderer.FaceLayer.EYES_OPEN to "eyes_open.png",
        AvatarLayerRenderer.FaceLayer.EYES_CLOSED to "eyes_closed.png",
        AvatarLayerRenderer.FaceLayer.MOUTH_CLOSED to "mouth_closed.png",
        AvatarLayerRenderer.FaceLayer.MOUTH_PARTIAL to "mouth_partial.png",
        AvatarLayerRenderer.FaceLayer.MOUTH_OPEN to "mouth_open.png"
    )

    data class AvatarAssets(
        val portrait: Bitmap,
        /** Empty unless all six masks are present and valid. */
        val facialLayers: Map<AvatarLayerRenderer.FaceLayer, Bitmap>
    )

    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ivan-avatar-assets").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var cachedAssets: AvatarAssets? = null
    private var isLoading = false
    private val pendingCallbacks = mutableListOf<(AvatarAssets?) -> Unit>()

    fun requestAvatarAssets(context: Context, callback: (AvatarAssets?) -> Unit) {
        cachedAssets?.let { assets ->
            mainHandler.post { callback(assets) }
            return
        }

        synchronized(lock) {
            cachedAssets?.let { assets ->
                mainHandler.post { callback(assets) }
                return
            }
            pendingCallbacks += callback
            if (isLoading) return
            isLoading = true
        }

        val appContext = context.applicationContext
        worker.execute {
            val decoded = runCatching { decodeAvatarAssets(appContext) }.getOrNull()
            val callbacks = synchronized(lock) {
                cachedAssets = decoded
                isLoading = false
                pendingCallbacks.toList().also { pendingCallbacks.clear() }
            }
            mainHandler.post {
                callbacks.forEach { pending -> pending(decoded) }
            }
        }
    }

    private fun decodeAvatarAssets(context: Context): AvatarAssets? {
        val portrait = decodeCroppedBitmap(context, PORTRAIT_NAME, requireAlpha = false)
            ?: return null

        // Never mix a partial set with the flattened portrait: doing so could
        // erase only some original features or paint duplicate facial details.
        val layers = linkedMapOf<AvatarLayerRenderer.FaceLayer, Bitmap>()
        for ((layer, fileName) in maskNames) {
            val bitmap = decodeCroppedBitmap(
                context,
                "$MASK_DIRECTORY/$fileName",
                requireAlpha = true
            )
            if (bitmap == null) {
                layers.values.forEach { it.recycle() }
                return AvatarAssets(portrait = portrait, facialLayers = emptyMap())
            }
            layers[layer] = bitmap
        }
        return AvatarAssets(portrait = portrait, facialLayers = layers.toMap())
    }

    /**
     * Returns a cropped ARGB bitmap, or null for a missing, corrupt, wrongly
     * sized, or non-alpha mask. No asset error escapes into the view lifecycle.
     */
    private fun decodeCroppedBitmap(
        context: Context,
        assetPath: String,
        requireAlpha: Boolean
    ): Bitmap? = runCatching {
        context.assets.open(assetPath).use { stream ->
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val source = BitmapFactory.decodeStream(stream, null, options)
                ?: return@use null
            try {
                if (source.width != SOURCE_WIDTH || source.height != SOURCE_HEIGHT) {
                    return@use null
                }
                if (requireAlpha && !source.hasAlpha()) return@use null

                Bitmap.createBitmap(
                    source,
                    CROP_LEFT,
                    CROP_TOP,
                    CROP_RIGHT - CROP_LEFT,
                    CROP_BOTTOM - CROP_TOP
                ).copy(Bitmap.Config.ARGB_8888, false)
            } finally {
                source.recycle()
            }
        }
    }.getOrNull()
}
