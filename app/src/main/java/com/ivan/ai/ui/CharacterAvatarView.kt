package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Lightweight 2D face animation for the approved light-hoodie portrait.
 * The portrait remains the only body layer. Atlas patches are restricted to
 * facial features; unmasked lower-body cells are deliberately never composited.
 */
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

    private val portrait: Bitmap? = AvatarBitmapProvider.getPortrait(context)
    private val poseLayers: List<Bitmap> = AvatarBitmapProvider.getFrames(context)
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE9B9A5.toInt() }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF49352D.toInt() }
    private val destination = RectF()
    private val sourcePatch = Rect()
    private val destinationPatch = RectF()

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
            duration = 5_200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val base = portrait ?: return
        if (width <= 0 || height <= 0) return

        val inset = 2f * density
        val scale = minOf(
            (width - inset * 2f) / base.width,
            (height - inset * 2f) / base.height
        )
        val drawWidth = base.width * scale
        val drawHeight = base.height * scale
        destination.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )

        val cycle = phase * (2f * PI).toFloat()
        val breath = 1f + sin(cycle) * 0.0035f
        val verticalDrift = sin(cycle) * destination.height() * 0.0025f
        val headSway = sin(cycle * 0.5f) * 0.22f

        canvas.save()
        canvas.translate(destination.centerX(), destination.centerY() + verticalDrift)
        canvas.rotate(headSway)
        canvas.scale(breath, breath)
        canvas.translate(-destination.centerX(), -destination.centerY())
        canvas.drawBitmap(base, null, destination, bitmapPaint)

        drawEyeLayer(canvas)
        drawMouthLayer(canvas)
        drawGaze(canvas)
        canvas.restore()
    }

    /** Only the eye-region crop is composited; no pose or torso pixels are drawn. */
    private fun drawEyeLayer(canvas: Canvas) {
        val frame = when (avatarState) {
            AvatarState.LISTENING -> poseLayers.getOrNull(4)
            AvatarState.THINKING -> poseLayers.getOrNull(2)
            AvatarState.SPEAKING, AvatarState.IDLE -> poseLayers.getOrNull(4)
        } ?: return

        sourcePatch.set(
            (frame.width * 0.29f).toInt(), (frame.height * 0.30f).toInt(),
            (frame.width * 0.71f).toInt(), (frame.height * 0.44f).toInt()
        )
        destinationPatch.set(
            destination.left + destination.width() * 0.335f,
            destination.top + destination.height() * 0.225f,
            destination.left + destination.width() * 0.665f,
            destination.top + destination.height() * 0.305f
        )
        featurePaint.alpha = 205
        canvas.drawBitmap(frame, sourcePatch, destinationPatch, featurePaint)
        featurePaint.alpha = 255

        val blink = blinkAmount()
        if (blink > 0.02f) {
            val eyeY = destination.top + destination.height() * 0.263f
            val eyeWidth = destination.width() * 0.060f
            val eyeHeight = destination.height() * 0.012f
            skinPaint.alpha = (blink * 235f).toInt().coerceIn(0, 235)
            for (eyeX in floatArrayOf(
                destination.left + destination.width() * 0.405f,
                destination.left + destination.width() * 0.595f
            )) {
                canvas.drawOval(
                    eyeX - eyeWidth, eyeY - eyeHeight,
                    eyeX + eyeWidth, eyeY + eyeHeight, skinPaint
                )
                canvas.drawLine(
                    eyeX - eyeWidth * 0.75f, eyeY,
                    eyeX + eyeWidth * 0.75f, eyeY, eyePaint
                )
            }
            skinPaint.alpha = 255
        }
    }

    /**
     * Use only the atlas mouth crop. No synthetic dark oval, teeth overlay,
     * or face-sized patch is drawn over the portrait.
     */
    private fun drawMouthLayer(canvas: Canvas) {
        if (poseLayers.size <= 5) return
        val selected = when (avatarState) {
            AvatarState.SPEAKING -> {
                val syllable = (phase * 7f).toInt() % 3
                if (syllable == 1) poseLayers[5] else poseLayers[3]
            }
            AvatarState.THINKING -> poseLayers.getOrNull(2) ?: poseLayers[4]
            AvatarState.LISTENING, AvatarState.IDLE -> poseLayers[4]
        }

        sourcePatch.set(
            (selected.width * 0.405f).toInt(), (selected.height * 0.505f).toInt(),
            (selected.width * 0.595f).toInt(), (selected.height * 0.645f).toInt()
        )
        destinationPatch.set(
            destination.left + destination.width() * 0.435f,
            destination.top + destination.height() * 0.365f,
            destination.left + destination.width() * 0.565f,
            destination.top + destination.height() * 0.435f
        )
        featurePaint.alpha = if (avatarState == AvatarState.SPEAKING) 235 else 190
        canvas.drawBitmap(selected, sourcePatch, destinationPatch, featurePaint)
        featurePaint.alpha = 255
    }

    private fun drawGaze(canvas: Canvas) {
        val shift = when (avatarState) {
            AvatarState.IDLE -> sin(phase * 2f * PI.toFloat()) * 0.0025f
            AvatarState.LISTENING -> 0.003f
            AvatarState.THINKING -> -0.0045f
            AvatarState.SPEAKING -> sin(phase * 2f * PI.toFloat() * 2f) * 0.003f
        }
        val pupilRadius = destination.width() * 0.005f
        val pupilY = destination.top + destination.height() * 0.263f
        for (eyeX in floatArrayOf(
            destination.left + destination.width() * (0.405f + shift),
            destination.left + destination.width() * (0.595f + shift)
        )) {
            canvas.drawCircle(eyeX, pupilY, pupilRadius, eyePaint)
        }
    }

    private fun blinkAmount(): Float {
        val cycle = (phase * 1.7f) % 1f
        val center = if (avatarState == AvatarState.SPEAKING) 0.76f else 0.42f
        val distance = abs(cycle - center)
        return (1f - distance / 0.055f).coerceIn(0f, 1f)
    }
}
