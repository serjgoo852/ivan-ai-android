package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Layered 2D rig for the approved teenager.
 *
 * The light-hoodie portrait remains the fixed identity/body layer. The 3x3 atlas
 * contributes only clipped eye/mouth patches and transparent lower-body gesture
 * layers; complete source cells are never displayed as slideshow frames.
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
    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE9B9A5.toInt() }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF49352D.toInt() }
    private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF542B32.toInt() }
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
        val availableWidth = width - inset * 2f
        val availableHeight = height - inset * 2f
        val scale = minOf(availableWidth / base.width, availableHeight / base.height)
        val drawWidth = base.width * scale
        val drawHeight = base.height * scale
        destination.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )

        val breath = 1f + sin(phase * (2f * PI).toFloat()) * 0.0045f
        val verticalDrift = sin(phase * (2f * PI).toFloat()) * destination.height() * 0.003f
        canvas.save()
        canvas.translate(destination.centerX(), destination.centerY() + verticalDrift)
        canvas.scale(breath, breath)
        canvas.translate(-destination.centerX(), -destination.centerY())
        canvas.drawBitmap(base, null, destination, bitmapPaint)

        drawGestureLayer(canvas)
        drawEyeLayer(canvas)
        drawMouthLayer(canvas)
        drawGaze(canvas)
        canvas.restore()
    }

    /**
     * Draw only the shoulder/arm/hand portion of pose cells, never their heads.
     * Adjacent layers cross-fade continuously so the body does not jump between
     * complete photographs.
     */
    private fun drawGestureLayer(canvas: Canvas) {
        if (poseLayers.size < 8 || avatarState == AvatarState.IDLE) return
        val sequence = when (avatarState) {
            AvatarState.LISTENING -> intArrayOf(0, 0)
            AvatarState.THINKING -> intArrayOf(2, 2)
            AvatarState.SPEAKING -> intArrayOf(3, 0, 7, 1)
            AvatarState.IDLE -> intArrayOf(4, 4)
        }
        val segment = if (sequence.size == 2) 0f else phase * sequence.size
        val index = segment.toInt().coerceIn(0, sequence.lastIndex)
        val first = sequence[index]
        val second = sequence[(index + 1) % sequence.size]
        val blend = if (sequence.size == 2) 0f else smoothStep(segment - index)
        val top = destination.top + destination.height() * 0.405f
        val clip = RectF(destination.left, top, destination.right, destination.bottom)
        canvas.save()
        canvas.clipRect(clip)
        drawLowerPose(canvas, poseLayers[first], 1f - blend, top)
        if (blend > 0.001f && second != first) {
            drawLowerPose(canvas, poseLayers[second], blend, top)
        }
        canvas.restore()
    }

    private fun drawLowerPose(canvas: Canvas, bitmap: Bitmap, alpha: Float, targetTop: Float) {
        if (alpha <= 0f) return
        sourcePatch.set(0, (bitmap.height * 0.34f).toInt(), bitmap.width, bitmap.height)
        destinationPatch.set(
            destination.left,
            targetTop,
            destination.right,
            destination.bottom
        )
        layerPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        canvas.drawBitmap(bitmap, sourcePatch, destinationPatch, layerPaint)
        layerPaint.alpha = 255
    }

    /** Eye patches are independent from mouth patches and the hoodie/body layer. */
    private fun drawEyeLayer(canvas: Canvas) {
        val frame = when (avatarState) {
            AvatarState.LISTENING -> poseLayers.getOrNull(4)
            AvatarState.THINKING -> poseLayers.getOrNull(2)
            AvatarState.SPEAKING, AvatarState.IDLE -> poseLayers.getOrNull(4)
        } ?: return
        sourcePatch.set(
            (frame.width * 0.20f).toInt(), (frame.height * 0.28f).toInt(),
            (frame.width * 0.80f).toInt(), (frame.height * 0.47f).toInt()
        )
        destinationPatch.set(
            destination.left + destination.width() * 0.205f,
            destination.top + destination.height() * 0.205f,
            destination.left + destination.width() * 0.795f,
            destination.top + destination.height() * 0.315f
        )
        featurePaint.alpha = 218
        canvas.drawBitmap(frame, sourcePatch, destinationPatch, featurePaint)
        featurePaint.alpha = 255

        val blink = blinkAmount()
        if (blink > 0.02f) {
            val eyeY = destination.top + destination.height() * 0.263f
            val eyeWidth = destination.width() * 0.064f
            val eyeHeight = destination.height() * 0.014f
            skinPaint.alpha = (blink * 245f).toInt().coerceIn(0, 245)
            for (eyeX in floatArrayOf(
                destination.left + destination.width() * 0.405f,
                destination.left + destination.width() * 0.595f
            )) {
                canvas.drawOval(
                    eyeX - eyeWidth, eyeY - eyeHeight,
                    eyeX + eyeWidth, eyeY + eyeHeight, skinPaint
                )
                canvas.drawLine(
                    eyeX - eyeWidth * 0.8f, eyeY,
                    eyeX + eyeWidth * 0.8f, eyeY, eyePaint
                )
            }
            skinPaint.alpha = 255
        }
    }

    /** Open-mouth source patches are composited only over the mouth, not the full face. */
    private fun drawMouthLayer(canvas: Canvas) {
        val neutral = poseLayers.getOrNull(4) ?: return
        val openA = poseLayers.getOrNull(3) ?: neutral
        val openB = poseLayers.getOrNull(5) ?: openA
        val segment = phase * 7f
        val speakingOpen = avatarState == AvatarState.SPEAKING
        val selected = when (avatarState) {
            AvatarState.SPEAKING -> if ((segment.toInt() % 3) == 1) openB else openA
            AvatarState.LISTENING -> neutral
            AvatarState.THINKING -> poseLayers.getOrNull(2) ?: neutral
            AvatarState.IDLE -> neutral
        }
        sourcePatch.set(
            (selected.width * 0.365f).toInt(), (selected.height * 0.485f).toInt(),
            (selected.width * 0.635f).toInt(), (selected.height * 0.675f).toInt()
        )
        destinationPatch.set(
            destination.left + destination.width() * 0.395f,
            destination.top + destination.height() * 0.355f,
            destination.left + destination.width() * 0.605f,
            destination.top + destination.height() * 0.445f
        )
        featurePaint.alpha = if (speakingOpen) 245 else 205
        canvas.drawBitmap(selected, sourcePatch, destinationPatch, featurePaint)
        featurePaint.alpha = 255

        if (speakingOpen) {
            val pulse = (0.5f + 0.5f * sin(phase * 2f * PI.toFloat() * 7f)).coerceIn(0f, 1f)
            val mouthWidth = destination.width() * 0.043f
            val mouthHeight = destination.height() * (0.009f + pulse * 0.023f)
            val centerX = destination.centerX()
            val centerY = destination.top + destination.height() * 0.402f
            canvas.drawOval(
                centerX - mouthWidth, centerY - mouthHeight,
                centerX + mouthWidth, centerY + mouthHeight, mouthPaint
            )
            if (pulse > 0.58f) {
                canvas.drawOval(
                    centerX - mouthWidth * 0.55f, centerY - mouthHeight * 0.55f,
                    centerX + mouthWidth * 0.55f, centerY,
                    whitePaint
                )
            }
        }
    }

    private fun drawGaze(canvas: Canvas) {
        val shift = when (avatarState) {
            AvatarState.IDLE -> sin(phase * 2f * PI.toFloat()) * 0.003f
            AvatarState.LISTENING -> 0.004f
            AvatarState.THINKING -> -0.006f
            AvatarState.SPEAKING -> sin(phase * 2f * PI.toFloat() * 2f) * 0.004f
        }
        val pupilRadius = destination.width() * 0.006f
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
        val distance = kotlin.math.abs(cycle - center)
        return (1f - distance / 0.055f).coerceIn(0f, 1f)
    }

    private fun smoothStep(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
