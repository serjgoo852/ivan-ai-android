package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

internal object AvatarBitmapProvider {
    @Volatile private var cached: Bitmap? = null

    fun get(context: Context): Bitmap? {
        cached?.let { return it }
        return synchronized(this) {
            cached?.let { return@synchronized it }
            context.assets.open("f057f76e-3300-4d03-8aeb-c550385ad345.png").use {
                BitmapFactory.decodeStream(it).also { bitmap -> cached = bitmap }
            }
        }
    }
}
