package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

class CharacterAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var avatarState: AvatarState = AvatarState.IDLE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var animationPhase = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val portrait = AvatarBitmapProvider.get(context)
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF173B70.toInt()
        style = Paint.Style.FILL
    }
    private val portraitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35CDBA.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnimation()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3_200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                animationPhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return

        val cx = width / 2f
        val cy = height / 2f
        val radius = side * 0.47f
        val wave = sin(animationPhase * 2f * PI).toFloat()
        val scale = when (avatarState) {
            AvatarState.IDLE -> 1f + 0.006f * wave
            AvatarState.LISTENING -> 1f
            AvatarState.THINKING -> 1f
            AvatarState.SPEAKING -> 1f + 0.012f * sin(animationPhase * 8f * PI).toFloat()
        }
        val tilt = when (avatarState) {
            AvatarState.LISTENING -> -1.2f
            AvatarState.THINKING -> 1.2f
            AvatarState.SPEAKING -> 0.6f * wave
            AvatarState.IDLE -> 0.25f * wave
        }
        val bob = if (avatarState == AvatarState.SPEAKING) {
            1.1f * density * sin(animationPhase * 8f * PI).toFloat()
        } else {
            0f
        }

        canvas.drawCircle(cx, cy, radius, backgroundPaint)
        canvas.save()
        canvas.rotate(tilt, cx, cy)
        canvas.scale(scale, scale, cx, cy)
        portrait?.let {
            val target = RectF(cx - radius, cy - radius + bob, cx + radius, cy + radius + bob)
            canvas.drawBitmap(it, null, target, portraitPaint)
        }
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.restore()
    }
}
