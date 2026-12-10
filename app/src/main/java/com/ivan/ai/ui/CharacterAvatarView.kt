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

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF173B70.toInt()
        style = Paint.Style.FILL
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD8B5.toInt()
        style = Paint.Style.FILL
    }
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF26364C.toInt()
        style = Paint.Style.FILL
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF55D6BE.toInt()
        style = Paint.Style.FILL
    }
    private val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17243A.toInt()
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.4f * density
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF55D6BE.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17243A.toInt()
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

        val centerX = width / 2f
        val centerY = height / 2f
        val radius = side * 0.46f
        val breath = if (avatarState == AvatarState.IDLE) {
            1f + 0.025f * sin(animationPhase * 2f * PI).toFloat()
        } else {
            1f
        }

        canvas.drawCircle(centerX, centerY, radius, backgroundPaint)
        canvas.save()
        canvas.scale(breath, breath, centerX, centerY)

        val headRadius = radius * 0.48f
        val headCenterX = centerX
        val headCenterY = centerY - radius * 0.12f
        val headTilt = when (avatarState) {
            AvatarState.LISTENING -> -9f
            AvatarState.THINKING -> 8f
            else -> 0f
        }

        val body = RectF(
            centerX - radius * 0.34f,
            centerY + radius * 0.30f,
            centerX + radius * 0.34f,
            centerY + radius * 0.82f
        )
        canvas.drawRoundRect(body, radius * 0.22f, radius * 0.22f, bodyPaint)

        canvas.save()
        canvas.rotate(headTilt, headCenterX, headCenterY)
        canvas.drawCircle(headCenterX, headCenterY, headRadius, facePaint)

        val hairPath = Path().apply {
            moveTo(headCenterX - headRadius * 0.92f, headCenterY - headRadius * 0.10f)
            quadTo(
                headCenterX - headRadius * 0.72f,
                headCenterY - headRadius * 1.12f,
                headCenterX + headRadius * 0.10f,
                headCenterY - headRadius * 0.94f
            )
            quadTo(
                headCenterX + headRadius * 0.88f,
                headCenterY - headRadius * 0.78f,
                headCenterX + headRadius * 0.92f,
                headCenterY - headRadius * 0.08f
            )
            quadTo(
                headCenterX + headRadius * 0.28f,
                headCenterY - headRadius * 0.52f,
                headCenterX - headRadius * 0.28f,
                headCenterY - headRadius * 0.36f
            )
            close()
        }
        canvas.drawPath(hairPath, hairPaint)

        val eyeY = headCenterY + headRadius * 0.10f
        val eyeOffset = headRadius * 0.38f
        val blink = avatarState == AvatarState.IDLE &&
            (animationPhase in 0.43f..0.49f || animationPhase in 0.91f..0.96f)
        if (blink) {
            canvas.drawLine(
                headCenterX - eyeOffset - headRadius * 0.08f,
                eyeY,
                headCenterX - eyeOffset + headRadius * 0.08f,
                eyeY,
                featurePaint
            )
            canvas.drawLine(
                headCenterX + eyeOffset - headRadius * 0.08f,
                eyeY,
                headCenterX + eyeOffset + headRadius * 0.08f,
                eyeY,
                featurePaint
            )
        } else {
            val eyeRadius = if (avatarState == AvatarState.LISTENING) {
                headRadius * 0.085f
            } else {
                headRadius * 0.065f
            }
            val gazeY = if (avatarState == AvatarState.THINKING) -headRadius * 0.035f else 0f
            canvas.drawCircle(headCenterX - eyeOffset, eyeY + gazeY, eyeRadius, eyePaint)
            canvas.drawCircle(headCenterX + eyeOffset, eyeY + gazeY, eyeRadius, eyePaint)
        }

        val mouthWidth = headRadius * 0.34f
        val mouthCenterY = headCenterY + headRadius * 0.48f
        when (avatarState) {
            AvatarState.SPEAKING -> {
                val opening = 0.10f + 0.16f * (0.5f + 0.5f * sin(animationPhase * 8f * PI).toFloat())
                val mouth = RectF(
                    headCenterX - mouthWidth / 2f,
                    mouthCenterY - headRadius * opening,
                    headCenterX + mouthWidth / 2f,
                    mouthCenterY + headRadius * opening
                )
                canvas.drawOval(mouth, featurePaint)
            }
            AvatarState.THINKING -> {
                canvas.drawLine(
                    headCenterX - mouthWidth * 0.35f,
                    mouthCenterY,
                    headCenterX + mouthWidth * 0.35f,
                    mouthCenterY - headRadius * 0.015f,
                    featurePaint
                )
            }
            AvatarState.LISTENING -> {
                canvas.drawOval(
                    RectF(
                        headCenterX - mouthWidth * 0.20f,
                        mouthCenterY - headRadius * 0.04f,
                        headCenterX + mouthWidth * 0.20f,
                        mouthCenterY + headRadius * 0.12f
                    ),
                    featurePaint
                )
            }
            AvatarState.IDLE -> {
                canvas.drawArc(
                    RectF(
                        headCenterX - mouthWidth / 2f,
                        mouthCenterY - headRadius * 0.05f,
                        headCenterX + mouthWidth / 2f,
                        mouthCenterY + headRadius * 0.24f
                    ),
                    15f,
                    150f,
                    false,
                    accentPaint
                )
            }
        }
        canvas.restore()

        if (avatarState == AvatarState.LISTENING || avatarState == AvatarState.SPEAKING) {
            canvas.drawCircle(centerX, centerY, radius * 0.88f, accentPaint)
        }
        canvas.restore()
    }
}
