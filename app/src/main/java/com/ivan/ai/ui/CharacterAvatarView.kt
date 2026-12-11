package com.ivan.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.ivan.ai.model.AvatarState
import kotlin.math.PI
import kotlin.math.sin

/**
 * Single-source portrait renderer.
 *
 * The approved atlas cells contain complete, opaque faces rather than isolated
 * transparent eye/mouth sprites. Compositing those crops over the base portrait
 * duplicates facial features, so the renderer deliberately draws only the
 * approved light-hoodie portrait until properly segmented feature assets exist.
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
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()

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
        canvas.restore()
    }
}
