package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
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
            val previous = field
            val now = SystemClock.uptimeMillis()
            motionFrom = motionAmplitudeAt(now)
            motionFromState = field
            field = value
            motionTarget = motionAmplitudeFor(value)
            transitionStartedAt = now
            Log.i(TAG_AVATAR_DIAGNOSTICS,
                "STATE_VIEW id=$id old=$previous new=$value attached=$isAttachedToWindow " +
                    "shown=$isShown size=\${width}x$height animatorRunning=\${animator?.isStarted == true}"
            )
            postInvalidateOnAnimation()
        }

    private var portrait: Bitmap? = null
    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    private var animator: ValueAnimator? = null
    private var motionFrom = motionAmplitudeFor(AvatarState.IDLE)
    private var motionTarget = motionFrom
    private var motionFromState = AvatarState.IDLE
    private var transitionStartedAt = SystemClock.uptimeMillis()
    private var lastLifecycleDiagnostic: String? = null
    private var lastDrawDiagnosticAt = 0L

    /** Latest speech envelope for a future validated mouth layer; never drawn here. */
    internal var speechPoseForLayer = AvatarLayerRenderer.SpeechPose(
        phaseRadians = 0f,
        mouthOpen = 0f
    )
        private set

    init {
        // Asset decoding and crop/copy happen on AvatarBitmapProvider's worker.
        AvatarBitmapProvider.requestPortrait(context.applicationContext) { bitmap ->
            portrait = bitmap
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
        val signature = "attached=$isAttachedToWindow shown=$isShown size=\${width}x$height " +
            "shouldAnimate=$shouldAnimate animatorRunning=\${animator?.isStarted == true}"
        if (signature != lastLifecycleDiagnostic) {
            lastLifecycleDiagnostic = signature
            Log.i(TAG_AVATAR_DIAGNOSTICS, "LIFECYCLE_VIEW id=$id $signature")
        }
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
        // Speech phase is retained for a future independently masked mouth.
        // Never paint a mouth over the flattened RGB portrait.
        speechPoseForLayer = motion.speechPose

        val pivot = AvatarLayerRenderer.layers().single().pivot
        val pivotX = destination.left + destination.width() * pivot.x
        val pivotY = destination.top + destination.height() * pivot.y
        val saveCount = canvas.save()
        canvas.translate(motion.translationX, motion.translationY)
        canvas.rotate(motion.rotationDegrees, pivotX, pivotY)
        canvas.scale(motion.scale, motion.scale, pivotX, pivotY)
        if (now - lastDrawDiagnosticAt >= DRAW_DIAGNOSTIC_INTERVAL_MS) {
            lastDrawDiagnosticAt = now
            Log.i(TAG_AVATAR_DIAGNOSTICS,
                "DRAW_VIEW id=$id state=$avatarState size=\${width}x$height " +
                    "translationX=\${motion.translationX} translationY=\${motion.translationY} " +
                    "rotationDegrees=\${motion.rotationDegrees} scale=\${motion.scale} " +
                    "animatorRunning=\${animator?.isStarted == true}"
            )
        }
        // One continuous portrait only: no atlas switching, cross-fades or
        // duplicate facial/body layers. All expensive asset work stays off draw.
        canvas.drawBitmap(image, null, destination, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    private fun motionAmplitudeFor(state: AvatarState): Float = when (state) {
        AvatarState.IDLE -> 0.006f
        AvatarState.LISTENING -> 0.010f
        AvatarState.THINKING -> 0.012f
        AvatarState.SPEAKING -> 0.016f
    }

    private companion object {
        const val TAG_AVATAR_DIAGNOSTICS = "IvanAvatarDiag"
        const val DRAW_DIAGNOSTIC_INTERVAL_MS = 1_000L
        const val MIN_ANIMATED_SIZE_DP = 32f
        const val STATE_TRANSITION_MS = 420L
        const val INVALIDATION_TICK_MS = 50L
    }
}
