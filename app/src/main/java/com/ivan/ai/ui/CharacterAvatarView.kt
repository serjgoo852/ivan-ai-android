package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.util.Log
import com.ivan.ai.model.AvatarState

/**
 * Draws the approved portrait as one continuous image.
 *
 * State-specific movement is interpolated over time. The source remains a
 * flattened portrait, so no artificial facial/body cut-outs are composited.
 */
class CharacterAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var avatarState: AvatarState = AvatarState.IDLE
        set(value) {
            if (field == value) return
            val now = SystemClock.uptimeMillis()
            motionFrom = motionAmplitudeAt(now)
            motionFromState = field
            field = value
            motionTarget = motionAmplitudeFor(value)
            transitionStartedAt = now
            postInvalidateOnAnimation()
        }

    private var portrait: Bitmap? = null
    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    // Populated only as a complete, validated six-mask set.
    private val facialLayerBitmaps = mutableMapOf<AvatarLayerRenderer.FaceLayer, Bitmap>()
    private var animator: ValueAnimator? = null
    private var motionFrom = motionAmplitudeFor(AvatarState.IDLE)
    private var motionTarget = motionFrom
    private var motionFromState = AvatarState.IDLE
    private var transitionStartedAt = SystemClock.uptimeMillis()

    /** Latest transition-smoothed speech envelope used by the validated mouth layer. */
    internal var speechPoseForLayer = AvatarLayerRenderer.SpeechPose(
        phaseRadians = 0f,
        mouthOpen = 0f
    )
        private set

    init {
        // Asset decoding and crop/copy happen on AvatarBitmapProvider's worker.
        AvatarBitmapProvider.requestAvatarAssets(context.applicationContext) { assets ->
            portrait = assets?.portrait
            facialLayerBitmaps.clear()
            if (assets != null) {
                logBitmapAlphaBounds("portrait", assets.portrait)
                assets.facialLayers.forEach { (layer, bitmap) ->
                    logBitmapAlphaBounds(layer.name.lowercase(), bitmap)
                }
                if (assets.facialLayers.size == AvatarLayerRenderer.FaceLayer.entries.size) {
                    facialLayerBitmaps.putAll(assets.facialLayers)
                }
            }
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimationLifecycle()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimationLifecycle()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateAnimationLifecycle()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateAnimationLifecycle()
    }

    private fun updateAnimationLifecycle() {
        val shouldAnimate = isAttachedToWindow &&
            isShown &&
            width >= MIN_ANIMATED_SIZE_DP * density &&
            height >= MIN_ANIMATED_SIZE_DP * density
        if (shouldAnimate) startAnimation() else stopAnimation()
    }

    private fun startAnimation() {
        if (animator?.isStarted == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = INVALIDATION_TICK_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { postInvalidateOnAnimation() }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    private fun transitionProgressAt(now: Long): Float =
        ((now - transitionStartedAt).toFloat() / STATE_TRANSITION_MS).coerceIn(0f, 1f)

    private fun motionAmplitudeAt(now: Long): Float {
        val progress = transitionProgressAt(now)
        val eased = progress * progress * (3f - 2f * progress)
        return motionFrom + (motionTarget - motionFrom) * eased
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val image = portrait ?: return

        // Reserve enough edge room for the bounded portrait sway and scale.
        val inset = 4f * density
        val availableWidth = (width - inset * 2f).coerceAtLeast(1f)
        val availableHeight = (height - inset * 2f).coerceAtLeast(1f)
        val scale = minOf(
            availableWidth / image.width,
            availableHeight / image.height
        )
        val drawWidth = image.width * scale
        val drawHeight = image.height * scale
        destination.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )

        val now = SystemClock.uptimeMillis()
        val speaking = avatarState == AvatarState.SPEAKING
        val motion = AvatarLayerRenderer.calculateMotion(
            state = avatarState,
            nowMs = now,
            density = density,
            breathingAmplitude = motionAmplitudeAt(now),
            speaking = speaking,
            fromState = motionFromState,
            transitionProgress = transitionProgressAt(now)
        )
        // The same transition-smoothed envelope drives both motion and mouth frames.
        // Facial compositing is enabled only for a complete validated mask set.
        speechPoseForLayer = motion.speechPose
        val facePose = AvatarLayerRenderer.calculateFacialPose(
            nowMs = now,
            speaking = speaking,
            mouthOpenOverride = motion.speechPose.mouthOpen
        )

        val pivot = AvatarLayerRenderer.layers().single().pivot
        val pivotX = destination.left + destination.width() * pivot.x
        val pivotY = destination.top + destination.height() * pivot.y
        val saveCount = canvas.save()
        canvas.translate(motion.translationX, motion.translationY)
        canvas.rotate(motion.rotationDegrees, pivotX, pivotY)
        canvas.scale(motion.scale, motion.scale, pivotX, pivotY)
        // Draw the continuous portrait first, then pixel-aligned facial overlays.
        // Asset decoding stays off the UI thread; only bitmap compositing occurs here.
        canvas.drawBitmap(image, null, destination, bitmapPaint)
        // Facial PNG overlays are temporarily disabled: the current device build
        // composites a magnified eye/skin fragment over the approved portrait.
        // Keep the original portrait intact until every mask's pixel bounds are verified.
        canvas.restoreToCount(saveCount)
    }

    /**
     * Composites only the complete validated set of full-canvas overlays.
     * The restore patch hides the flattened original features before the
     * replacement eye and mouth layers are drawn at their original coordinates.
     */
    private fun drawFacialLayers(
        canvas: Canvas,
        bounds: RectF,
        pose: AvatarLayerRenderer.FacialPose
    ) {
        // The flattened portrait already contains its original eyes and mouth.
        // Without every approved overlay, draw none of them to avoid doubles.
        if (facialLayerBitmaps.size != AvatarLayerRenderer.FaceLayer.entries.size) return

        val restore = facialLayerBitmaps[AvatarLayerRenderer.FaceLayer.FACE_RESTORE]
            ?: return
        canvas.drawBitmap(restore, null, bounds, bitmapPaint)

        val openEyes = facialLayerBitmaps[AvatarLayerRenderer.FaceLayer.EYES_OPEN]
        val closedEyes = facialLayerBitmaps[AvatarLayerRenderer.FaceLayer.EYES_CLOSED]
        drawLayerWithAlpha(canvas, openEyes, bounds, (1f - pose.blinkClosed).coerceIn(0f, 1f))
        drawLayerWithAlpha(canvas, closedEyes, bounds, pose.blinkClosed.coerceIn(0f, 1f))

        val mouthLayer = when (pose.mouthFrame) {
            AvatarLayerRenderer.MouthFrame.CLOSED ->
                AvatarLayerRenderer.FaceLayer.MOUTH_CLOSED
            AvatarLayerRenderer.MouthFrame.PARTIAL ->
                AvatarLayerRenderer.FaceLayer.MOUTH_PARTIAL
            AvatarLayerRenderer.MouthFrame.OPEN ->
                AvatarLayerRenderer.FaceLayer.MOUTH_OPEN
        }
        facialLayerBitmaps[mouthLayer]?.let {
            canvas.drawBitmap(it, null, bounds, bitmapPaint)
        }
    }

    /**
     * One-shot diagnostics for each decoded/cropped bitmap, logged before its
     * first draw. Coordinates are relative to the cropped bitmap.
     */
    private fun logBitmapAlphaBounds(label: String, bitmap: Bitmap) {
        var minX = bitmap.width
        var minY = bitmap.height
        var maxX = -1
        var maxY = -1
        var partialMinX = bitmap.width
        var partialMinY = bitmap.height
        var partialMaxX = -1
        var partialMaxY = -1
        var nonZeroAlpha = 0
        var partialAlpha = 0
        val row = IntArray(bitmap.width)

        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in row.indices) {
                val alpha = (row[x] ushr 24) and 0xFF
                if (alpha > 0) {
                    nonZeroAlpha++
                    minX = minOf(minX, x)
                    minY = minOf(minY, y)
                    maxX = maxOf(maxX, x)
                    maxY = maxOf(maxY, y)
                }
                if (alpha in 1..254) {
                    partialAlpha++
                    partialMinX = minOf(partialMinX, x)
                    partialMinY = minOf(partialMinY, y)
                    partialMaxX = maxOf(partialMaxX, x)
                    partialMaxY = maxOf(partialMaxY, y)
                }
            }
        }

        val opaqueBounds = if (maxX >= 0) "[$minX,$minY..$maxX,$maxY]" else "empty"
        val partialBounds = if (partialMaxX >= 0) {
            "[$partialMinX,$partialMinY..$partialMaxX,$partialMaxY]"
        } else {
            "empty"
        }
        Log.i(
            AVATAR_DIAGNOSTICS_TAG,
            "bitmap=$label size=${bitmap.width}x${bitmap.height} " +
                "alphaNonZero=$nonZeroAlpha bboxNonZero=$opaqueBounds " +
                "alphaPartial=$partialAlpha bboxPartial=$partialBounds"
        )
    }

    private fun drawLayerWithAlpha(
        canvas: Canvas,
        bitmap: Bitmap?,
        bounds: RectF,
        opacity: Float
    ) {
        if (bitmap == null || opacity <= 0f) return
        val previousAlpha = bitmapPaint.alpha
        bitmapPaint.alpha = (opacity * 255f).toInt().coerceIn(0, 255)
        canvas.drawBitmap(bitmap, null, bounds, bitmapPaint)
        bitmapPaint.alpha = previousAlpha
    }

    private fun motionAmplitudeFor(state: AvatarState): Float = when (state) {
        AvatarState.IDLE -> 0.006f
        AvatarState.LISTENING -> 0.010f
        AvatarState.THINKING -> 0.012f
        AvatarState.SPEAKING -> 0.016f
    }

    private companion object {
        const val AVATAR_DIAGNOSTICS_TAG = "IvanAvatarAlpha"
        const val MIN_ANIMATED_SIZE_DP = 32f
        const val STATE_TRANSITION_MS = 420L
        const val INVALIDATION_TICK_MS = 16L
    }
}
