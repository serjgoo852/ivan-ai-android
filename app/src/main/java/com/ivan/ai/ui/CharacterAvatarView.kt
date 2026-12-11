package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.cos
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
    private val portraitClipPath = Path()
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35CDBA.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val effectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35CDBA.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35CDBA.toInt()
        style = Paint.Style.FILL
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
            duration = 2_400L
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
        val radius = side * 0.43f
        val wave = sin(animationPhase * 2f * PI).toFloat()
        val speakingWave = sin(animationPhase * 10f * PI).toFloat()
        val scale = when (avatarState) {
            AvatarState.IDLE -> 1f + 0.009f * wave
            AvatarState.LISTENING -> 1f + 0.004f * wave
            AvatarState.THINKING -> 1f + 0.006f * sin(animationPhase * 4f * PI).toFloat()
            AvatarState.SPEAKING -> 1f + 0.014f * speakingWave
        }
        val tilt = when (avatarState) {
            AvatarState.LISTENING -> -0.8f
            AvatarState.THINKING -> 1.0f * wave
            AvatarState.SPEAKING -> 0.45f * speakingWave
            AvatarState.IDLE -> 0.2f * wave
        }
        val bob = if (avatarState == AvatarState.SPEAKING) {
            1.5f * density * speakingWave
        } else 0f

        canvas.drawCircle(cx, cy, radius * 1.08f, backgroundPaint)
        canvas.save()
        portraitClipPath.reset()
        portraitClipPath.addCircle(cx, cy, radius * 1.08f, Path.Direction.CW)
        canvas.clipPath(portraitClipPath)
        canvas.rotate(tilt, cx, cy)
        canvas.scale(scale, scale, cx, cy)
        portrait?.let {
            // Preserve the tall portrait's aspect ratio; never stretch the hoodie crop into a square.
            val fitScale = minOf(
                (radius * 2.16f) / it.width,
                (radius * 2.16f) / it.height
            )
            val drawWidth = it.width * fitScale
            val drawHeight = it.height * fitScale
            val target = RectF(
                cx - drawWidth / 2f,
                cy - drawHeight / 2f + bob,
                cx + drawWidth / 2f,
                cy + drawHeight / 2f + bob
            )
            canvas.drawBitmap(it, null, target, portraitPaint)
        }
        canvas.restore()

        when (avatarState) {
            AvatarState.IDLE -> {
                effectPaint.alpha = 100
                canvas.drawArc(
                    cx - radius * 1.12f, cy - radius * 1.12f,
                    cx + radius * 1.12f, cy + radius * 1.12f,
                    -90f + wave * 8f, 55f, false, effectPaint
                )
            }
            AvatarState.LISTENING -> {
                val pulse = 1f + 0.10f * (0.5f + 0.5f * wave)
                effectPaint.alpha = 220
                effectPaint.strokeWidth = 2.8f * density
                canvas.drawArc(
                    cx - radius * pulse * 1.12f, cy - radius * pulse * 1.12f,
                    cx + radius * pulse * 1.12f, cy + radius * pulse * 1.12f,
                    -48f, 96f, false, effectPaint
                )
                canvas.drawArc(
                    cx - radius * pulse * 1.12f, cy - radius * pulse * 1.12f,
                    cx + radius * pulse * 1.12f, cy + radius * pulse * 1.12f,
                    132f, 96f, false, effectPaint
                )
            }
            AvatarState.THINKING -> {
                val orbitRadius = radius * 1.18f
                for (i in 0..2) {
                    val angle = animationPhase * 2f * PI + i * (2f * PI / 3f)
                    val x = cx + cos(angle) * orbitRadius
                    val y = cy + sin(angle) * orbitRadius
                    dotPaint.alpha = 110 + i * 65
                    canvas.drawCircle(x.toFloat(), y.toFloat(), (2.5f + i) * density, dotPaint)
                }
            }
            AvatarState.SPEAKING -> {
                val barCount = 9
                val barGap = 4f * density
                val barWidth = 2.8f * density
                val totalWidth = barCount * barWidth + (barCount - 1) * barGap
                val startX = cx - totalWidth / 2f
                for (i in 0 until barCount) {
                    val phase = animationPhase * 8f * PI + i * 0.72
                    val heightFactor = 0.25f + 0.75f * (0.5f + 0.5f * sin(phase)).toFloat()
                    val barHeight = (5f + 15f * heightFactor) * density
                    val left = startX + i * (barWidth + barGap)
                    effectPaint.alpha = 230
                    effectPaint.strokeWidth = barWidth
                    canvas.drawLine(left, cy + radius * 0.78f, left, cy + radius * 0.78f - barHeight, effectPaint)
                }
            }
        }
        ringPaint.alpha = 235
        canvas.drawCircle(cx, cy, radius * 1.08f, ringPaint)
    }
}
