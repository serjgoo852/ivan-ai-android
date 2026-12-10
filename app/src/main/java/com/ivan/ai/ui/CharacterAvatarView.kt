package com.ivan.ai.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.ivan.ai.model.AvatarState

class CharacterAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var avatarState: AvatarState = AvatarState.IDLE
        set(value) {
            field = value
            invalidate()
        }

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF173B70.toInt()
        style = Paint.Style.FILL
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD8B5.toInt()
        style = Paint.Style.FILL
    }
    private val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17243A.toInt()
        style = Paint.Style.FILL
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF55D6BE.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return

        val centerX = width / 2f
        val centerY = height / 2f
        val radius = side * 0.46f

        canvas.drawCircle(centerX, centerY, radius, backgroundPaint)
        canvas.drawCircle(centerX, centerY, radius * 0.68f, facePaint)

        val eyeY = centerY - radius * 0.12f
        val eyeOffset = radius * 0.25f
        canvas.drawCircle(centerX - eyeOffset, eyeY, radius * 0.055f, featurePaint)
        canvas.drawCircle(centerX + eyeOffset, eyeY, radius * 0.055f, featurePaint)

        val mouth = RectF(
            centerX - radius * 0.18f,
            centerY + radius * 0.12f,
            centerX + radius * 0.18f,
            centerY + radius * 0.38f
        )
        when (avatarState) {
            AvatarState.SPEAKING -> canvas.drawOval(mouth, featurePaint)
            AvatarState.LISTENING -> canvas.drawArc(mouth, 10f, 160f, false, accentPaint)
            AvatarState.THINKING -> canvas.drawLine(
                centerX - radius * 0.14f,
                centerY + radius * 0.25f,
                centerX + radius * 0.14f,
                centerY + radius * 0.25f,
                accentPaint
            )
            AvatarState.IDLE -> canvas.drawArc(mouth, 15f, 150f, false, featurePaint)
        }

        if (avatarState == AvatarState.LISTENING || avatarState == AvatarState.SPEAKING) {
            canvas.drawCircle(centerX, centerY, radius * 0.88f, accentPaint)
        }
    }
}
