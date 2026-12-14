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
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Draws exactly one complete approved avatar image at a time.
 *
 * The atlas contains separate full-character poses, not detachable facial or
 * hand layers. State changes therefore replace the whole pose; images are
 * never composited, cross-faded, or drawn on top of one another.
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
    private var animator: ValueAnimator? = null
    private var motionFrom = motionAmplitudeFor(AvatarState.IDLE)
    private var motionTarget = motionFrom
    private var transitionStartedAt = SystemClock.uptimeMillis()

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

    private fun motionAmplitudeAt(now: Long): Float {
        val progress = ((now - transitionStartedAt).toFloat() / STATE_TRANSITION_MS)
            .coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        return motionFrom + (motionTarget - motionFrom) * eased
    }

    /**
     * Speaking alternates two complete atlas poses: mouth-open and neutral.
     * Each pose fades only to/from transparency before the next one is drawn.
     * There is never a frame where two faces or two sets of hands overlap.
     */
    private fun imageForCurrentState(now: Long): Pair<Bitmap, Int>? {
        val fallback = portrait ?: return null
        if (avatarState == AvatarState.IDLE) return Pair<Bitmap, Int>(fallback, 255)

        val poses = AvatarBitmapProvider.getFrames(context)
        val neutral = poses.getOrNull(NEUTRAL_POSE_INDEX) ?: return Pair<Bitmap, Int>(fallback, 255)

        return when (avatarState) {
            AvatarState.IDLE -> Pair<Bitmap, Int>(fallback, 255)
            AvatarState.LISTENING -> Pair<Bitmap, Int>(neutral, 255)
            AvatarState.THINKING -> Pair<Bitmap, Int>(
                poses.getOrNull(THINKING_POSE_INDEX) ?: neutral,
                255
            )
            AvatarState.SPEAKING -> {
                val segment = now % SPEAKING_CYCLE_MS
                val openPose = segment < SPEAKING_SEGMENT_MS
                val local = (segment % SPEAKING_SEGMENT_MS).toInt()
                val alpha: Int = when {
                    local < SPEAKING_FADE_MS ->
                        (local * 255 / SPEAKING_FADE_MS).coerceIn(0, 255)
                    local >= SPEAKING_SEGMENT_MS - SPEAKING_FADE_MS ->
                        ((SPEAKING_SEGMENT_MS - local) * 255 / SPEAKING_FADE_MS).coerceIn(0, 255)
                    else -> 255
                }
                val pose = if (openPose) {
                    poses.getOrNull(SPEAKING_OPEN_POSE_INDEX) ?: neutral
                } else {
                    neutral
                }
                Pair<Bitmap, Int>(pose, alpha)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val now = SystemClock.uptimeMillis()
        val selected = imageForCurrentState(now) ?: return
        val image = selected.first
        val poseAlpha = selected.second
        val isAtlasPose = avatarState != AvatarState.IDLE && image !== portrait
        val inset = if (isAtlasPose) 5f * density else 2f * density
        val availableWidth = (width - inset * 2f).coerceAtLeast(1f)
        val availableHeight = (height - inset * 2f).coerceAtLeast(1f)

        // Use the same scale basis for every atlas cell. Different cell widths
        // must not make the character jump in size when the pose changes.
        val scale = if (isAtlasPose) {
            minOf(
                availableWidth / ATLAS_CELL_MAX_WIDTH,
                availableHeight / ATLAS_CELL_MAX_HEIGHT
            )
        } else {
            minOf(availableWidth / image.width, availableHeight / image.height)
        }
        val drawWidth = image.width * scale
        val drawHeight = image.height * scale
        destination.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )

        val phase = (now % BREATH_PERIOD_MS).toFloat() / BREATH_PERIOD_MS
        val cycle = phase * (2f * PI).toFloat()
        val breathing = 1f + sin(cycle) * motionAmplitudeAt(now)
        val elapsedSeconds = now / 1_000f
        val motionFrequency = when (avatarState) {
            AvatarState.IDLE -> 0.22f
            AvatarState.LISTENING -> 0.38f
            AvatarState.THINKING -> 0.52f
            AvatarState.SPEAKING -> 1.05f
        }
        val motionCycle = elapsedSeconds * (2f * PI.toFloat()) * motionFrequency
        val bobAmplitudeDp = when (avatarState) {
            AvatarState.IDLE -> 0.12f
            AvatarState.LISTENING -> 0.55f
            AvatarState.THINKING -> 0.30f
            AvatarState.SPEAKING -> 0.85f
        }
        val tiltAmplitude = when (avatarState) {
            AvatarState.IDLE -> 0.04f
            AvatarState.LISTENING -> 0.18f
            AvatarState.THINKING -> 0.10f
            AvatarState.SPEAKING -> 0.16f
        }
        val bob = sin(motionCycle) * bobAmplitudeDp * density
        val tilt = sin(motionCycle * 0.5f) * tiltAmplitude
        val saveCount = canvas.save()
        canvas.translate(0f, bob)
        canvas.rotate(tilt, destination.centerX(), destination.centerY())
        canvas.scale(breathing, breathing, destination.centerX(), destination.centerY())
        bitmapPaint.alpha = poseAlpha
        // Exactly one complete bitmap is drawn in this pass.
        canvas.drawBitmap(image, null, destination, bitmapPaint)
        bitmapPaint.alpha = 255
        canvas.restoreToCount(saveCount)
    }

    private fun motionAmplitudeFor(state: AvatarState): Float = when (state) {
        AvatarState.IDLE -> 0.008f
        AvatarState.LISTENING -> 0.011f
        AvatarState.THINKING -> 0.009f
        AvatarState.SPEAKING -> 0.013f
    }

    private companion object {
        const val MIN_ANIMATED_SIZE_DP = 32f
        const val BREATH_PERIOD_MS = 3_800L
        const val STATE_TRANSITION_MS = 420L
        const val INVALIDATION_TICK_MS = 50L
        const val NEUTRAL_POSE_INDEX = 4
        const val THINKING_POSE_INDEX = 2
        const val SPEAKING_OPEN_POSE_INDEX = 3
        const val ATLAS_CELL_MAX_WIDTH = 245f
        const val ATLAS_CELL_MAX_HEIGHT = 317f
        const val SPEAKING_FADE_MS = 90
        const val SPEAKING_SEGMENT_MS = 900L
        const val SPEAKING_CYCLE_MS = SPEAKING_SEGMENT_MS * 2L
    }
}
