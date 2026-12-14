package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Renders one approved, complete portrait and animates it with continuous,
 * low-amplitude motion. No face, hand, or body layers are composited.
 *
 * The old implementation alternated complete atlas poses while speaking.
 * That changed the whole silhouette at a low frame rate and looked like a
 * slideshow. This view deliberately keeps one bitmap for every state and
 * drives motion from Choreographer so movement follows display frames.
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
            field = value
            motionTarget = motionAmplitudeFor(value)
            transitionStartedAt = now
            postInvalidateOnAnimation()
        }

    private val portrait: Bitmap? = AvatarBitmapProvider.getPortrait(context)
    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    private var motionFrom = motionAmplitudeFor(AvatarState.IDLE)
    private var motionTarget = motionFrom
    private var transitionStartedAt = SystemClock.uptimeMillis()
    private var animationScheduled = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!shouldAnimate()) {
                animationScheduled = false
                return
            }
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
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

    private fun shouldAnimate(): Boolean =
        isAttachedToWindow &&
            isShown &&
            width >= MIN_ANIMATED_SIZE_DP * density &&
            height >= MIN_ANIMATED_SIZE_DP * density

    private fun updateAnimationLifecycle() {
        if (shouldAnimate()) startAnimation() else stopAnimation()
    }

    private fun startAnimation() {
        if (animationScheduled) return
        animationScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopAnimation() {
        if (!animationScheduled) return
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        animationScheduled = false
    }

    private fun motionAmplitudeAt(now: Long): Float {
        val progress = ((now - transitionStartedAt).toFloat() / STATE_TRANSITION_MS)
            .coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        return motionFrom + (motionTarget - motionFrom) * eased
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = portrait ?: return
        if (width <= 0 || height <= 0) return

        // The same source bitmap and destination geometry are used in every
        // state. This prevents pose-to-pose jumps and duplicate silhouettes.
        val inset = 3f * density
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
        val seconds = now / 1_000f
        val breathPhase = seconds * TWO_PI / BREATH_PERIOD_SECONDS
        val breath = sin(breathPhase)
        val amplitude = motionAmplitudeAt(now)

        val stateFrequency = when (avatarState) {
            AvatarState.IDLE -> 0.17f
            AvatarState.LISTENING -> 0.20f
            AvatarState.THINKING -> 0.18f
            AvatarState.SPEAKING -> 0.23f
        }
        val statePhase = seconds * TWO_PI * stateFrequency

        // Two low-frequency sine waves avoid mechanical, repetitive bobbing.
        // Values are intentionally tiny: the character must not drift or
        // appear to detach at the shoulders, wrists, or edges of the frame.
        val breathingScale = 1f + breath * amplitude
        val verticalBreath = breath * 0.10f * density
        val bodyBob = sin(statePhase) * bodyBobAmplitudeDp() * density
        val bodySway = sin(statePhase * 0.63f + 0.7f) * BODY_SWAY_DP * density
        val bodyTilt = sin(statePhase * 0.47f) * bodyTiltAmplitude()

        val saveCount = canvas.save()
        canvas.translate(bodySway, verticalBreath + bodyBob)
        canvas.rotate(bodyTilt, destination.centerX(), destination.centerY())
        canvas.scale(
            breathingScale,
            breathingScale,
            destination.centerX(),
            destination.centerY()
        )
        bitmapPaint.alpha = 255
        canvas.drawBitmap(image, null, destination, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    private fun bodyBobAmplitudeDp(): Float = when (avatarState) {
        AvatarState.IDLE -> 0.10f
        AvatarState.LISTENING -> 0.16f
        AvatarState.THINKING -> 0.12f
        AvatarState.SPEAKING -> 0.20f
    }

    private fun bodyTiltAmplitude(): Float = when (avatarState) {
        AvatarState.IDLE -> 0.025f
        AvatarState.LISTENING -> 0.045f
        AvatarState.THINKING -> 0.035f
        AvatarState.SPEAKING -> 0.055f
    }

    private fun motionAmplitudeFor(state: AvatarState): Float = when (state) {
        AvatarState.IDLE -> 0.0035f
        AvatarState.LISTENING -> 0.0045f
        AvatarState.THINKING -> 0.0040f
        AvatarState.SPEAKING -> 0.0060f
    }

    private companion object {
        const val MIN_ANIMATED_SIZE_DP = 32f
        const val BREATH_PERIOD_SECONDS = 4.2f
        const val STATE_TRANSITION_MS = 620L
        const val BODY_SWAY_DP = 0.12f
        val TWO_PI = (2f * PI).toFloat()
    }
}
