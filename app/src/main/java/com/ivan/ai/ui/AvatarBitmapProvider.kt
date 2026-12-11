package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.roundToInt

internal object AvatarBitmapProvider {
    @Volatile private var cached: Bitmap? = null

    fun get(context: Context): Bitmap? {
        cached?.let { return it }
        return synchronized(this) {
            cached?.let { return@synchronized it }

            context.assets.open("f057f76e-3300-4d03-8aeb-c550385ad345.png").use { stream ->
                val source = BitmapFactory.decodeStream(stream) ?: return@synchronized null

                // Source layout is 1536x1024. Keep only the left, light-hoodie portrait:
                // exclude the blue title above and all footer cards below.
                val left = (source.width * (14f / 1536f)).roundToInt().coerceIn(0, source.width - 1)
                val top = (source.height * (63f / 1024f)).roundToInt().coerceIn(0, source.height - 1)
                val right = (source.width * (498f / 1536f)).roundToInt().coerceIn(left + 1, source.width)
                val bottom = (source.height * (864f / 1024f)).roundToInt().coerceIn(top + 1, source.height)
                val portrait = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
                if (portrait !== source) source.recycle()
                cached = portrait
                portrait
            }
        }
    }
}
