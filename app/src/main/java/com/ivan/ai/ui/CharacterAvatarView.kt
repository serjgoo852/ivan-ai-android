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
 * Renders one approved, complete light-hoodie portrait.
 *
 * The source atlas contains opaque complete poses, not isolated transparent
 * eye, mouth, arm or hand sprites. Never composite atlas cells over this
 * portrait: that duplicates facial features and causes alignment jumps.
 * Articulated parts require separately prepared transparent assets and pivots.
 *
 * Until those assets exist, motion is limited to subtle breathing. Every
 * avatar view uses the same monotonic clock, so attach/rebind cannot restart
 * the animation at a different phase. No face/body rotation or positional drift.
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = portrait ?: return
        if (width <= 0 || height <= 0) return

        val inset = 2f * density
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
        val phase = (now % BREATH_PERIOD_MS).toFloat() / BREATH_PERIOD_MS
        val cycle = phase * (2f * PI).toFloat()
        val breathing = 1f + sin(cycle) * motionAmplitudeAt(now)
        val saveCount = canvas.save()
        canvas.scale(breathing, breathing, destination.centerX(), destination.centerY())
        canvas.drawBitmap(image, null, destination, bitmapPaint)
        canvas.restoreToCount(saveCount)
    }

    private fun motionAmplitudeFor(state: AvatarState): Float = when (state) {
        AvatarState.IDLE -> 0.0022f
        AvatarState.LISTENING -> 0.0026f
        AvatarState.THINKING -> 0.0018f
        AvatarState.SPEAKING -> 0.0034f
    }

    private companion object {
        const val MIN_ANIMATED_SIZE_DP = 32f
        const val BREATH_PERIOD_MS = 6_800L
        const val STATE_TRANSITION_MS = 420L
        const val INVALIDATION_TICK_MS = 50L
    }
}
