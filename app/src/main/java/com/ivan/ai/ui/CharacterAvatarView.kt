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
import kotlin.math.sin

/**
 * Frame-based 2D avatar. Each state selects real pose/expression cells from the
 * approved 3x3 atlas; speaking alternates open-mouth frames for visible lip motion.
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

    private val frames = AvatarBitmapProvider.getFrames(context)
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE6F1FC.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35CDBA.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val framePath = Path()
    private val frameRect = RectF()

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
            duration = 3_600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun frameIndex(): Int {
        val beat = (phase * 6f).toInt()
        return when (avatarState) {
            AvatarState.IDLE -> if (beat % 6 == 5) 4 else 4
            AvatarState.LISTENING -> if (beat % 6 < 3) 2 else 1
            AvatarState.THINKING -> if (beat % 6 < 3) 8 else 2
            AvatarState.SPEAKING -> when (beat % 4) {
                0, 2 -> 3
                1 -> 7
                else -> 5
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val frame = frames.getOrNull(frameIndex()) ?: return

        val inset = 3f * density
        frameRect.set(inset, inset, width - inset, height - inset)
        val radius = 18f * density
        framePath.reset()
        framePath.addRoundRect(frameRect, radius, radius, Path.Direction.CW)
        canvas.drawRoundRect(frameRect, radius, radius, backgroundPaint)
        canvas.save()
        canvas.clipPath(framePath)

        // Fit the complete pose so raised hands and gestures are not cropped.
        val scale = minOf(frameRect.width() / frame.width, frameRect.height() / frame.height)
        val drawWidth = frame.width * scale
        val drawHeight = frame.height * scale
        val left = frameRect.centerX() - drawWidth / 2f
        val top = frameRect.centerY() - drawHeight / 2f
        canvas.drawBitmap(frame, null, RectF(left, top, left + drawWidth, top + drawHeight), imagePaint)

        // A brief eyelid stroke supplies an additional blink beat between source poses.
        val blinkWindow = phase in 0.47f..0.50f
        if (blinkWindow) {
            val eyeY = top + drawHeight * 0.485f
            val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF49352D.toInt()
                style = Paint.Style.STROKE
                strokeWidth = maxOf(1.5f * density, drawWidth * 0.009f)
                strokeCap = Paint.Cap.ROUND
            }
            for (eyeX in floatArrayOf(left + drawWidth * 0.39f, left + drawWidth * 0.61f)) {
                canvas.drawLine(eyeX - drawWidth * 0.035f, eyeY, eyeX + drawWidth * 0.035f, eyeY, eyePaint)
            }
        }
        canvas.restore()
        canvas.drawRoundRect(frameRect, radius, radius, borderPaint)
    }
}
